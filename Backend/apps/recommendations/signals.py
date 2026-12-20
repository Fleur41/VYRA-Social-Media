from django.db.models.signals import post_delete, post_save
from django.dispatch import receiver

from apps.accounts.models import UserSettings
from apps.social_graph.models import Mute

from .ranking import bump_version


@receiver(post_save, sender=UserSettings)
def _settings_changed(sender, instance, **kwargs):
    """Interests, personalization or feed order changed: drop cached rankings so they apply now."""
    bump_version(instance.user_id)


@receiver(post_delete, sender=Mute)
def _unmuted(sender, instance, **kwargs):
    """Cached rankings were made without them. (Muting needs nothing: each page drops muted people.)"""
    bump_version(instance.muter_id)
