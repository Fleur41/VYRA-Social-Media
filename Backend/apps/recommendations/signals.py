from django.db.models.signals import post_save
from django.dispatch import receiver

from apps.accounts.models import UserSettings

from .ranking import bump_version


@receiver(post_save, sender=UserSettings)
def _settings_changed(sender, instance, **kwargs):
    """Interests, personalization or feed order changed: drop cached rankings so they apply now."""
    bump_version(instance.user_id)
