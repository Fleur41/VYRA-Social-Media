from django.db.models.signals import post_delete
from django.dispatch import receiver

from .models import Audio


@receiver(post_delete, sender=Audio)
def delete_audio_file(sender, instance, **kwargs):
    if instance.file:
        instance.file.delete(save=False)
