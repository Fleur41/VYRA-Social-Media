"""
Video inspection with ffprobe/ffmpeg (installed in the Docker image and CI).

Runs only in Celery workers, never in request handlers. Media from remote
storage (S3) is copied to a temp file first, because ffmpeg needs a local path.
"""

import json
import os
import shutil

# Bandit B404/B603 reviewed: only ffmpeg/ffprobe, fixed argv, no shell, server-created temp paths.
import subprocess  # nosec B404
import tempfile
from contextlib import contextmanager
from dataclasses import dataclass

FFPROBE_TIMEOUT = 30
FFMPEG_TIMEOUT = 60


class VideoProcessingError(Exception):
    pass


@dataclass(frozen=True)
class VideoInfo:
    duration: float
    width: int
    height: int
    has_audio: bool


def tools_available():
    return bool(shutil.which("ffprobe") and shutil.which("ffmpeg"))


@contextmanager
def local_copy(field_file, suffix=""):
    """Yield a local filesystem path for a FieldFile, whatever the storage backend."""
    try:
        path = field_file.path  # FileSystemStorage
    except NotImplementedError:  # remote storage (S3) has no local path
        path = None
    if path and os.path.exists(path):
        yield path
        return
    fd, tmp = tempfile.mkstemp(suffix=suffix)
    try:
        with os.fdopen(fd, "wb") as out, field_file.open("rb") as src:
            for chunk in src.chunks():
                out.write(chunk)
        yield tmp
    finally:
        os.unlink(tmp)


def probe(path):
    cmd = ["ffprobe", "-v", "error", "-print_format", "json", "-show_format", "-show_streams", path]
    try:
        result = subprocess.run(cmd, capture_output=True, timeout=FFPROBE_TIMEOUT, check=True)  # nosec B603
        data = json.loads(result.stdout)
    except (subprocess.SubprocessError, json.JSONDecodeError) as exc:
        raise VideoProcessingError("File is not a readable video.") from exc
    streams = data.get("streams", [])
    video = next((s for s in streams if s.get("codec_type") == "video"), None)
    if not video:
        raise VideoProcessingError("No video stream found.")
    try:
        duration = float(data.get("format", {}).get("duration") or video.get("duration"))
    except (TypeError, ValueError) as exc:
        raise VideoProcessingError("Video duration could not be read.") from exc
    width, height = int(video.get("width", 0)), int(video.get("height", 0))
    # Respect rotation metadata so portrait phone videos report portrait dimensions.
    rotation = 0
    for side in video.get("side_data_list", []) or []:
        rotation = int(side.get("rotation", 0) or 0)
    if abs(rotation) in (90, 270):
        width, height = height, width
    if duration <= 0 or width <= 0 or height <= 0:
        raise VideoProcessingError("Video has invalid dimensions or duration.")
    has_audio = any(s.get("codec_type") == "audio" for s in streams)
    return VideoInfo(duration=duration, width=width, height=height, has_audio=has_audio)


def extract_thumbnail(path, at_seconds):
    """Return JPEG bytes of a single frame."""
    fd, out = tempfile.mkstemp(suffix=".jpg")
    os.close(fd)
    cmd = [
        "ffmpeg",
        "-v",
        "error",
        "-y",
        "-ss",
        f"{at_seconds:.2f}",
        "-i",
        path,
        "-frames:v",
        "1",
        "-vf",
        "scale='min(720,iw)':-2",
        "-q:v",
        "4",
        out,
    ]
    try:
        subprocess.run(cmd, capture_output=True, timeout=FFMPEG_TIMEOUT, check=True)  # nosec B603
        with open(out, "rb") as fh:
            data = fh.read()
    except subprocess.SubprocessError as exc:
        raise VideoProcessingError("Could not extract a thumbnail.") from exc
    finally:
        os.unlink(out)
    if not data:
        raise VideoProcessingError("Could not extract a thumbnail.")
    return data


def extract_audio(path):
    """Return AAC (m4a) bytes of the audio track."""
    fd, out = tempfile.mkstemp(suffix=".m4a")
    os.close(fd)
    cmd = ["ffmpeg", "-v", "error", "-y", "-i", path, "-vn", "-c:a", "aac", "-b:a", "128k", out]
    try:
        subprocess.run(cmd, capture_output=True, timeout=FFMPEG_TIMEOUT, check=True)  # nosec B603
        with open(out, "rb") as fh:
            return fh.read()
    except subprocess.SubprocessError as exc:
        raise VideoProcessingError("Could not extract audio.") from exc
    finally:
        os.unlink(out)


def replace_audio(video_path, audio_path, dest, duration):
    """
    Put `audio_path` in place of the video's own sound, cut or padded with silence to `duration`.
    The picture is copied as it is, so this is quick. Raises VideoProcessingError on failure.
    """
    cmd = [
        "ffmpeg",
        "-v",
        "error",
        "-y",
        "-i",
        video_path,
        "-i",
        audio_path,
        "-map",
        "0:v:0",
        "-map",
        "1:a:0",
        "-map_metadata",
        "-1",
        "-c:v",
        "copy",
        "-af",
        "apad",
        "-t",
        f"{duration:.3f}",
        "-c:a",
        "aac",
        "-b:a",
        "128k",
        "-ac",
        "2",
        "-movflags",
        "+faststart",
        dest,
    ]
    try:
        subprocess.run(cmd, capture_output=True, timeout=FFMPEG_TIMEOUT, check=True)  # nosec B603
    except subprocess.SubprocessError as exc:
        raise VideoProcessingError("Could not add the sound.") from exc
    if not os.path.exists(dest) or os.path.getsize(dest) == 0:
        raise VideoProcessingError("Could not add the sound.")
    return dest


def _scale_filter(short_side):
    """Fit the shorter side to `short_side` (never upscale), keeping even dimensions for H.264."""
    s = int(short_side)
    return f"scale='if(gt(iw,ih),-2,trunc(min({s},iw)/2)*2)':'if(gt(iw,ih),trunc(min({s},ih)/2)*2,-2)'"


def transcode(src, dest, short_side):
    """
    Re-encode to a widely playable MP4 (H.264 + AAC, streamable with faststart) whose shorter side
    is at most `short_side`. All container, stream and chapter metadata is dropped, so nothing
    the phone recorded (such as location or device details) survives. Rotation is applied to the
    pixels. Raises VideoProcessingError on failure.
    """
    from django.conf import settings

    cmd = [
        "ffmpeg",
        "-v",
        "error",
        "-y",
        "-i",
        src,
        "-map",
        "0:v:0",
        "-map",
        "0:a:0?",
        "-map_metadata",
        "-1",
        "-map_chapters",
        "-1",
        "-vf",
        _scale_filter(short_side),
        "-c:v",
        "libx264",
        "-preset",
        settings.VIDEO_PRESET,
        "-crf",
        str(settings.VIDEO_CRF),
        "-pix_fmt",
        "yuv420p",
        "-c:a",
        "aac",
        "-b:a",
        "128k",
        "-ac",
        "2",
        "-movflags",
        "+faststart",
        "-fflags",
        "+bitexact",
        dest,
    ]
    try:
        subprocess.run(cmd, capture_output=True, timeout=settings.VIDEO_TRANSCODE_TIMEOUT_SECONDS, check=True)  # nosec B603
    except subprocess.SubprocessError as exc:
        raise VideoProcessingError("Could not process this video.") from exc
    if not os.path.exists(dest) or os.path.getsize(dest) == 0:
        raise VideoProcessingError("Could not process this video.")
    return dest


def rendition_sizes(width, height):
    """(main, extras): the main file's short-side cap and the smaller versions worth making."""
    from django.conf import settings

    ladder = sorted(settings.VIDEO_RENDITIONS, reverse=True)  # e.g. [1080, 720, 480]
    short = min(width, height)
    main = min(ladder[0], short)
    return main, [r for r in ladder[1:] if r < main]
