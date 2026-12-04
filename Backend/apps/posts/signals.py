from django.db.models.signals import post_delete
from django.dispatch import receiver

from .models import MediaRendition, PostMedia


@receiver(post_delete, sender=PostMedia)
def delete_media_file(sender, instance, **kwargs):
    """Remove the stored file when its row is deleted (incl. cascades)."""
    if instance.file:
        instance.file.delete(save=False)
    if instance.thumbnail:
        instance.thumbnail.delete(save=False)


@receiver(post_delete, sender=MediaRendition)
def delete_rendition_file(sender, instance, **kwargs):
    if instance.file:
        instance.file.delete(save=False)
