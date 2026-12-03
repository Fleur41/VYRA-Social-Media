import json
import logging
import tempfile
import zipfile
from datetime import timedelta

from django.conf import settings
from django.core.files import File
from django.core.serializers.json import DjangoJSONEncoder
from django.db import transaction
from django.utils import timezone
from rest_framework.exceptions import Throttled

from common.exceptions import Conflict

from .collectors import SECTIONS
from .models import DataExport

logger = logging.getLogger(__name__)
S = DataExport.Status

README = """Your VYRA data
================
Exported {when} for @{username}.

Each .json file is one area of your account. Media you uploaded is in the folders
next to them (posts/, stories/, audio/, attachments/, profile/).

Messages: conversations list every member, but only the messages and attachments
you sent are included. Other people's messages are theirs.
Moderation: decisions about you are included as you see them in the app.
Who reported something is never shared.

This archive is deleted from VYRA's servers {ttl} days after it was prepared.
"""


@transaction.atomic
def request_export(user):
    if DataExport.objects.filter(user=user, status__in=[S.PENDING, S.RUNNING]).exists():
        raise Conflict("Your export is already being prepared.")
    cooldown = timezone.now() - timedelta(hours=settings.DATA_EXPORT_COOLDOWN_HOURS)
    recent = (
        DataExport.objects.filter(user=user, status=S.READY, created_at__gte=cooldown).order_by("-created_at").first()
    )
    if recent:
        wait = int((recent.created_at - cooldown).total_seconds())
        raise Throttled(wait=wait, detail="You can request a new export once a day. Your last one is still available.")
    export = DataExport.objects.create(user=user)
    from .tasks import build_export

    transaction.on_commit(lambda: build_export.delay(str(export.pk)))
    return export


def build(export):
    """Write the archive to a temp file, then into private storage. Never logs content."""
    export.status = S.RUNNING
    export.save(update_fields=["status", "updated_at"])
    user = export.user
    try:
        with tempfile.TemporaryFile() as tmp:
            with zipfile.ZipFile(tmp, "w", compression=zipfile.ZIP_DEFLATED) as archive:
                archive.writestr(
                    "README.txt",
                    README.format(
                        when=timezone.now().isoformat(timespec="minutes"),
                        username=user.username,
                        ttl=settings.DATA_EXPORT_TTL_DAYS,
                    ),
                )
                for name, collect in SECTIONS.items():
                    data, files = collect(user)
                    archive.writestr(
                        f"{name}.json", json.dumps(data, cls=DjangoJSONEncoder, ensure_ascii=False, indent=2)
                    )
                    for path, field_file in files:
                        try:
                            with field_file.open("rb") as src, archive.open(path, "w") as dst:
                                for chunk in iter(lambda: src.read(1024 * 1024), b""):
                                    dst.write(chunk)
                        except (FileNotFoundError, OSError):
                            archive.writestr(f"{path}.missing.txt", "This file was no longer in storage.")
            tmp.seek(0)
            export.file.save("export.zip", File(tmp), save=False)
            export.size_bytes = export.file.size
    except Exception as exc:
        logger.exception("data_export_failed id=%s", export.pk)
        export.status, export.error = S.FAILED, type(exc).__name__[:200]
        export.save(update_fields=["status", "error", "updated_at"])
        return export
    now = timezone.now()
    export.status, export.completed_at = S.READY, now
    export.expires_at = now + timedelta(days=settings.DATA_EXPORT_TTL_DAYS)
    export.save(update_fields=["status", "file", "size_bytes", "completed_at", "expires_at", "updated_at"])
    logger.info("data_export_ready id=%s bytes=%d", export.pk, export.size_bytes)
    _notify(export)
    return export


def _notify(export):
    from apps.notifications.tasks import send_push

    send_push.delay(
        [str(export.user_id)],
        "VYRA",
        "Your data export is ready to download.",
        {"type": "data_export", "export_id": str(export.pk), "channel": "account"},
        f"export-{export.pk}",
    )


def expire_old(now=None):
    now = now or timezone.now()
    expired = 0
    for export in DataExport.objects.filter(status=S.READY, expires_at__lte=now):
        export.file.delete(save=False)
        export.status, export.size_bytes = S.EXPIRED, 0
        export.save(update_fields=["status", "file", "size_bytes", "updated_at"])
        expired += 1
    # Failed or stuck exports don't need to linger either.
    stale = now - timedelta(days=settings.DATA_EXPORT_TTL_DAYS)
    DataExport.objects.filter(status__in=[S.FAILED, S.EXPIRED], created_at__lt=stale).delete()
    return expired
