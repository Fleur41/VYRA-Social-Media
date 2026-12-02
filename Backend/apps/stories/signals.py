from django.db.models.signals import post_delete
from django.dispatch import receiver

from .models import Story


@receiver(post_delete, sender=Story)
def delete_story_file(sender, instance, **kwargs):
    if instance.media:
        instance.media.delete(save=False)
