from django.conf import settings
from django.core.exceptions import ValidationError
from PIL import Image, UnidentifiedImageError

ALLOWED_IMAGE_FORMATS = {"JPEG", "PNG", "WEBP", "GIF", "HEIF"}
ALLOWED_VIDEO_CONTENT_TYPES = {"video/mp4", "video/quicktime", "video/webm"}
ALLOWED_VIDEO_EXTENSIONS = {"mp4", "mov", "webm"}


def validate_image_file(file):
    if file.size > settings.MAX_IMAGE_UPLOAD_BYTES:
        raise ValidationError("Image is too large.")
    try:
        pos = file.tell()
        with Image.open(file) as img:
            img.verify()  # detects truncated/corrupt or non-image files
            fmt = img.format
        file.seek(pos)
    except (UnidentifiedImageError, OSError, SyntaxError) as exc:
        raise ValidationError("Upload a valid image.") from exc
    if fmt not in ALLOWED_IMAGE_FORMATS:
        raise ValidationError(f"Unsupported image format: {fmt}.")


def validate_video_file(file):
    if file.size > settings.MAX_VIDEO_UPLOAD_BYTES:
        raise ValidationError("Video is too large.")
    ext = file.name.rsplit(".", 1)[-1].lower() if "." in file.name else ""
    content_type = getattr(file, "content_type", "")
    if ext not in ALLOWED_VIDEO_EXTENSIONS or (content_type and content_type not in ALLOWED_VIDEO_CONTENT_TYPES):
        raise ValidationError("Unsupported video format. Use MP4, MOV or WebM.")
    # Deep container inspection / transcoding happens asynchronously (Phase 3).


def strip_image_metadata(file):
    """
    Re-encode an image without EXIF/metadata (removes GPS location, device info).
    Orientation is applied to the pixels first so the photo still displays upright.
    Returns (ContentFile, width, height).
    """
    import io

    from django.core.files.base import ContentFile
    from PIL import ImageOps

    file.seek(0)
    with Image.open(file) as img:
        fmt = img.format or "JPEG"
        if fmt == "GIF" and getattr(img, "is_animated", False):
            file.seek(0)
            return ContentFile(file.read(), name=file.name), img.width, img.height
        upright = ImageOps.exif_transpose(img)
        save_fmt = "JPEG" if fmt in ("HEIF", "MPO") else fmt
        if save_fmt == "JPEG" and upright.mode not in ("RGB", "L"):
            upright = upright.convert("RGB")
        buf = io.BytesIO()
        # Pillow does not write EXIF/ICC text chunks unless explicitly passed.
        upright.save(buf, format=save_fmt)
        width, height = upright.size
    name = file.name if save_fmt == fmt else file.name.rsplit(".", 1)[0] + ".jpg"
    return ContentFile(buf.getvalue(), name=name), width, height
