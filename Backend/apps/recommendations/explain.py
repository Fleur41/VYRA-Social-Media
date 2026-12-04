"""'Why am I seeing this?': the same signals the rankers use, spelled out for one post."""

from datetime import timedelta

from django.utils import timezone

from apps.social_graph.selectors import is_following

from . import ranking as r

CONTROLS = [
    "Not interested: show posts like this less",
    "Mute or unfollow the account",
    "Edit interests, turn personalization off or reset recommendations in Settings",
    "Switch Home to Latest for newest first",
]


def why(viewer, post):
    reasons = []
    author = post.author
    if author.pk == viewer.pk:
        return {"reasons": ["This is your post."], "controls": [], "personalization_enabled": r.personalized(viewer)}
    if is_following(viewer, author):
        reasons.append(f"You follow @{author.username}.")
    else:
        reasons.append(f"It's a public post, and you don't follow @{author.username} yet.")
    if r.personalized(viewer):
        stats = r.author_activity(viewer).get(author.pk)
        if stats and stats["interactions"]:
            reasons.append(f"You've liked, saved or commented on posts from @{author.username} recently.")
        if stats and stats["hidden"]:
            reasons.append(f"You marked a post from @{author.username} as Not interested, so they're shown less.")
        tags = sorted(r.interests(viewer).intersection(h.name for h in post.hashtags.all()))
        if tags:
            reasons.append(f"It's tagged #{tags[0]}, one of your interests.")
    else:
        reasons.append("Personalization is off, so your interests and activity aren't used.")
    if post.created_at >= timezone.now() - timedelta(hours=24):
        reasons.append("It was posted in the last day.")
    if post.like_count + post.comment_count >= 20:
        reasons.append("Lots of people are liking and commenting on it.")
    return {"reasons": reasons, "controls": CONTROLS, "personalization_enabled": r.personalized(viewer)}


def summary(viewer):
    """What currently shapes your recommendations (the controls screen)."""
    from apps.interactions.models import PostHide

    prefs = r.prefs(viewer)
    activity = r.author_activity(viewer)
    return {
        "personalization_enabled": r.personalized(viewer),
        "interests": sorted(r.interests(viewer)) if r.personalized(viewer) else [],
        "home_feed_order": getattr(prefs, "home_feed_order", "ranked"),
        "recommendations_reset_at": getattr(prefs, "recommendations_reset_at", None),
        "activity_considered_since": r.activity_since(viewer) if r.personalized(viewer) else None,
        "accounts_with_activity": len([a for a in activity.values() if a["interactions"]]),
        "not_interested_count": PostHide.objects.filter(user=viewer).count(),
        "never_used": [
            "Your private messages",
            "Your AURI conversations",
            "Your contacts or location",
            "Anything from before your last reset",
        ],
    }
