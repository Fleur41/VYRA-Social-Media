from datetime import timedelta

from django.conf import settings
from django.core.exceptions import ValidationError as DjangoValidationError
from django.core.mail import send_mail
from django.db import transaction
from django.utils import timezone
from rest_framework.exceptions import ValidationError

from common.validators import strip_image_metadata, validate_image_file

from .models import ProblemReport


@transaction.atomic
def report_problem(user, *, category, description, screenshot=None, **device):
    clean = None
    if screenshot is not None:
        try:
            validate_image_file(screenshot)
            clean, _, _ = strip_image_metadata(screenshot)  # no location or device details in the file
        except DjangoValidationError as exc:
            raise ValidationError({"screenshot": exc.messages}) from exc
    report = ProblemReport(user=user, category=category, description=description.strip(), **device)
    if clean is not None:
        report.screenshot.save(clean.name, clean, save=False)
    report.save()
    transaction.on_commit(lambda: _tell_support(report))
    return report


def _tell_support(report):
    # The team reads the details in the admin; the email only says there's something to read.
    send_mail(
        subject=f"[VYRA] New problem report ({report.get_category_display()})",
        message=f"Report {report.pk} from user {report.user_id}. Open it in the admin to read it.",
        from_email=None,
        recipient_list=[settings.SUPPORT_EMAIL],
        fail_silently=True,
    )


def close(report, reply=""):
    report.status, report.closed_at = ProblemReport.Status.CLOSED, timezone.now()
    if reply:
        report.reply = reply
    report.save(update_fields=["status", "closed_at", "reply", "updated_at"])


def purge_closed():
    cutoff = timezone.now() - timedelta(days=settings.SUPPORT_RETENTION_DAYS)
    count = 0
    for report in ProblemReport.objects.filter(status=ProblemReport.Status.CLOSED, closed_at__lt=cutoff).iterator():
        report.delete()  # signal removes the screenshot
        count += 1
    return count
