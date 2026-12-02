from django.db.models.signals import post_delete
from django.dispatch import receiver

from .models import Attachment, Message


@receiver(post_delete, sender=Attachment)
def delete_attachment_file(sender, instance, **kwargs):
    if instance.file:
        instance.file.delete(save=False)


def drop_translations(message_ids):
    """Cached translations of private messages must not outlive them."""
    from apps.translation.models import Translation

    Translation.objects.filter(source_type=Translation.SourceType.MESSAGE, source_id__in=message_ids).delete()


@receiver(post_delete, sender=Message)
def delete_message_translations(sender, instance, **kwargs):
    drop_translations([instance.pk])
