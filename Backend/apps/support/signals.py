from django.db.models.signals import post_delete
from django.dispatch import receiver

from .models import ProblemReport


@receiver(post_delete, sender=ProblemReport)
def delete_screenshot(sender, instance, **kwargs):
    if instance.screenshot:
        instance.screenshot.delete(save=False)
