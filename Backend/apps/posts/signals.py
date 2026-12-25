from django.db import transaction
from django.db.models.signals import post_delete
from django.dispatch import receiver

from .models import MediaRendition, PostMedia


def _delete_file(field):
    """Once the row is gone for good: undoing the transaction couldn't bring the file back."""
    if field:
        storage, name = field.storage, field.name
        transaction.on_commit(lambda: storage.delete(name))


@receiver(post_delete, sender=PostMedia)
def delete_media_file(sender, instance, **kwargs):
    """Remove the stored file when its row is deleted (incl. cascades)."""
    _delete_file(instance.file)
    _delete_file(instance.thumbnail)


@receiver(post_delete, sender=MediaRendition)
def delete_rendition_file(sender, instance, **kwargs):
    _delete_file(instance.file)
