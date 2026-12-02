FROM python:3.13-slim

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    PIP_NO_CACHE_DIR=1

WORKDIR /app

# ffmpeg/ffprobe (video inspection, thumbnails, audio extraction in the Celery worker).
# Static binaries from a pinned image: far smaller/faster than ~200 apt packages.
COPY --from=mwader/static-ffmpeg:7.1 /ffmpeg /ffprobe /usr/local/bin/

COPY requirements/ requirements/
RUN pip install -r requirements/base.txt

COPY . .

RUN useradd --create-home vyra && chown -R vyra /app
USER vyra

EXPOSE 8000
# ASGI: serves HTTP and WebSockets (Django Channels).
CMD ["uvicorn", "config.asgi:application", "--host", "0.0.0.0", "--port", "8000", "--workers", "3", "--proxy-headers"]
