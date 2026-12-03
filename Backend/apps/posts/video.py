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
