from django.db.models.signals import post_delete
from django.dispatch import receiver

from .models import DataExport


@receiver(post_delete, sender=DataExport)
def delete_archive(sender, instance, **kwargs):
    """Remove the archive when its row goes, including when the account is deleted."""
    if instance.file:
        instance.file.delete(save=False)
