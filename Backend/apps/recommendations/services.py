from django.db import transaction
from django.utils import timezone

from apps.accounts.models import UserSettings

from .ranking import bump_version


@transaction.atomic
def reset_recommendations(user, *, clear_interests=False, clear_not_interested=False):
    """
    Start fresh: activity before now no longer shapes Home, Reels or Explore. Optionally
    clear chosen interests and 'Not interested' choices too (kept by default: both are
    things you asked for explicitly).
    """
    from apps.interactions.models import PostHide

    prefs, _ = UserSettings.objects.get_or_create(user=user)
    prefs.recommendations_reset_at = timezone.now()
    fields = ["recommendations_reset_at", "updated_at"]
    if clear_interests:
        prefs.interests = []
        fields.append("interests")
    prefs.save(update_fields=fields)
    if clear_not_interested:
        PostHide.objects.filter(user=user).delete()
    bump_version(user.pk)
    return prefs
