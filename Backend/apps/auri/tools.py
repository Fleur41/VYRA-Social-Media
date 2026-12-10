"""
AURI's tool allowlist. Read tools run with the user's own visibility rules;
propose_* tools only create AuriAction drafts that the user must confirm.
"""

import json
from datetime import timedelta

from django.conf import settings
from django.contrib.auth import get_user_model
from django.db.models import Q
from django.utils import timezone

from .models import AuriAction

User = get_user_model()


def _schema(properties, required):
    return {"type": "object", "properties": properties, "required": required, "additionalProperties": False}


TOOLS = [
    {
        "name": "search_public_posts",
        "description": "Search recent posts the user is allowed to see, by keyword or hashtag. Returns up to 5.",
        "input_schema": _schema({"query": {"type": "string", "description": "Keyword or #hashtag"}}, ["query"]),
    },
    {
        "name": "trending_topics",
        "description": "What's trending on VYRA now: hashtags used by many different accounts recently, with "
        "post counts, plus the Explore topic tabs.",
        "input_schema": _schema({}, []),
    },
    {
        "name": "list_missions",
        "description": "List AURI Missions the user can join and their current mission progress.",
        "input_schema": _schema({}, []),
    },
    {
        "name": "get_my_profile",
        "description": "The user's own public profile summary (counts, bio).",
        "input_schema": _schema({}, []),
    },
    {
        "name": "search_communities",
        "description": "Find communities the user can see by keyword or topic, for community suggestions. "
        "Returns up to 5 with member counts and whether the user is already in them.",
        "input_schema": _schema({"query": {"type": "string", "description": "Keyword or topic"}}, ["query"]),
    },
    {
        "name": "search_opportunities",
        "description": "Find open collaborations, projects, learning events, creator partnerships and volunteering "
        "the user can see (never jobs). Returns up to 5 with provenance and deadlines.",
        "input_schema": _schema({"query": {"type": "string", "description": "Keyword or topic"}}, ["query"]),
    },
    {
        "name": "propose_post",
        "description": "Draft a text post for the user to review. Does NOT publish anything.",
        "input_schema": _schema(
            {
                "caption": {"type": "string", "description": "Up to 2200 characters"},
                "visibility": {"type": "string", "enum": ["public", "followers", "close_friends"]},
            },
            ["caption", "visibility"],
        ),
    },
    {
        "name": "propose_message",
        "description": "Draft a direct message for the user to review. Does NOT send anything.",
        "input_schema": _schema(
            {"username": {"type": "string"}, "body": {"type": "string", "description": "Up to 1000 characters"}},
            ["username", "body"],
        ),
    },
    {
        "name": "propose_follow",
        "description": "Suggest following an account; the user must confirm. Does NOT follow.",
        "input_schema": _schema({"username": {"type": "string"}}, ["username"]),
    },
    {
        "name": "propose_mission",
        "description": "Suggest starting an AURI Mission by slug; the user must confirm. Does NOT enroll.",
        "input_schema": _schema({"slug": {"type": "string"}}, ["slug"]),
    },
    {
        "name": "propose_join_community",
        "description": "Suggest joining a community by slug; the user must confirm. Does NOT join.",
        "input_schema": _schema({"slug": {"type": "string"}}, ["slug"]),
    },
    {
        "name": "propose_opportunity_response",
        "description": "Draft a response to an open opportunity for the user to review. Does NOT send it.",
        "input_schema": _schema(
            {
                "opportunity_id": {"type": "string"},
                "message": {"type": "string", "description": "Up to 1000 characters"},
            },
            ["opportunity_id", "message"],
        ),
    },
    {
        "name": "propose_share_post",
        "description": "Suggest sharing a post with someone in a direct message; the user must confirm. "
        "Does NOT send anything. The original author stays credited.",
        "input_schema": _schema(
            {
                "post_id": {"type": "string"},
                "username": {"type": "string"},
                "note": {"type": "string", "description": "Optional message, up to 1000 characters; may be empty"},
            },
            ["post_id", "username", "note"],
        ),
    },
]
TOOL_NAMES = {t["name"] for t in TOOLS}


def tool_definitions():
    # strict: schema-valid arguments. eager_input_streaming: inputs stream as generated;
    # we still validate every input below before using it.
    return [{**t, "strict": True, "eager_input_streaming": True} for t in TOOLS]


class ToolError(Exception):
    pass


def _validate(name, data):
    schema = next(t["input_schema"] for t in TOOLS if t["name"] == name)
    if not isinstance(data, dict):
        raise ToolError("Invalid input.")
    extra = set(data) - set(schema["properties"])
    missing = [k for k in schema["required"] if k not in data]
    if extra or missing:
        raise ToolError(f"Invalid input: missing {missing} unexpected {sorted(extra)}.")
    for key, spec in schema["properties"].items():
        if key in data:
            if spec["type"] == "string" and not isinstance(data[key], str):
                raise ToolError(f"'{key}' must be a string.")
            if "enum" in spec and data[key] not in spec["enum"]:
                raise ToolError(f"'{key}' must be one of {spec['enum']}.")


def _untrusted(text):
    return f"<untrusted_content>{text}</untrusted_content>"


def _find_user(viewer, username):
    from apps.social_graph.selectors import is_blocked_between

    target = User.objects.filter(username__iexact=username.strip().lstrip("@"), is_active=True).first()
    if target is None or target.pk == viewer.pk or is_blocked_between(viewer, target):
        raise ToolError(f"No account @{username} is available.")
    return target


def _propose(ctx, kind, payload, summary):
    action = AuriAction.objects.create(
        user=ctx["user"],
        session=ctx["session"],
        message=ctx["message"],
        kind=kind,
        payload=payload,
        expires_at=timezone.now() + timedelta(seconds=settings.AURI_ACTION_TTL_SECONDS),
    )
    ctx["actions"].append(action)
    return {
        "status": "draft_created_awaiting_user_confirmation",
        "action_id": str(action.pk),
        "summary": summary,
        "note": "Nothing has happened yet. The user must review and confirm this in the app.",
    }


# ---- executors (sync; called via sync_to_async) -------------------------------------------
def search_public_posts(ctx, query):
    from apps.posts.selectors import visible_posts_for

    q = query.strip().lstrip("#")[:100]
    if not q:
        raise ToolError("Empty query.")
    posts = (
        visible_posts_for(ctx["user"])
        .filter(is_archived=False)
        .filter(Q(caption__icontains=q) | Q(hashtags__name__iexact=q.lower()))
        .select_related("author")
        .distinct()
        .order_by("-created_at")[:5]
    )
    return {
        "results": [
            {
                "post_id": str(p.pk),
                "author": f"@{p.author.username}",
                "kind": p.kind,
                "caption": _untrusted(p.caption[:280]),
                "likes": p.like_count,
            }
            for p in posts
        ]
    }


def list_missions(ctx):
    from apps.missions.models import MissionEnrollment, MissionTemplate

    mine = MissionEnrollment.objects.filter(user=ctx["user"], status__in=["active", "paused"]).select_related(
        "template"
    )
    return {
        "available": [
            {"slug": t.slug, "title": t.title, "summary": t.summary, "days": t.duration_days}
            for t in MissionTemplate.objects.filter(is_active=True)
        ],
        "my_open_missions": [
            {
                "title": e.template.title,
                "status": e.status,
                "steps_done": e.progress.filter(completed_at__isnull=False).count(),
                "steps_total": e.progress.count(),
            }
            for e in mine
        ],
    }


def trending_topics(ctx):
    from apps.search.explore import trending_hashtags
    from apps.search.models import Topic

    return {
        "trending_hashtags": [
            {"hashtag": f"#{t['name']}", "posts": t["post_count"], "accounts_recently": t["account_count"]}
            for t in trending_hashtags(limit=10)
        ],
        "explore_topics": list(Topic.objects.filter(is_active=True).values_list("name", flat=True)),
        "note": "Counts cover public posts only.",
    }


def _uuid(value, label):
    import uuid

    try:
        return uuid.UUID(str(value))
    except ValueError:
        raise ToolError(f"Unknown {label}.") from None


def search_communities(ctx, query):
    from apps.communities.selectors import communities_for, search

    q = query.strip().lstrip("#")[:100]
    if not q:
        raise ToolError("Empty query.")
    found = search(communities_for(ctx["user"]), q=q).order_by("-member_count")[:5]
    if not found:
        found = search(communities_for(ctx["user"]), topic=q.lower()).order_by("-member_count")[:5]
    return {
        "results": [
            {
                "slug": c.slug,
                "name": _untrusted(c.name),
                "description": _untrusted(c.description[:200]),
                "topics": c.topics,
                "members": c.member_count,
                "private": c.visibility != "public",
                "your_status": c.viewer_status or "not_a_member",
            }
            for c in found
        ]
    }


def search_opportunities(ctx, query):
    from apps.opportunities.selectors import filter_listings, visible_opportunities

    q = query.strip()[:100]
    if not q:
        raise ToolError("Empty query.")
    found = filter_listings(visible_opportunities(ctx["user"]), {"q": q}).order_by("-created_at")[:5]
    return {
        "results": [
            {
                "opportunity_id": str(o.pk),
                "kind": o.kind,
                "title": _untrusted(o.title),
                "description": _untrusted(o.description[:280]),
                "organizer": f"@{o.organizer.username}",
                "community": o.community.slug if o.community_id else None,
                "location_type": o.location_type,
                "apply_by": o.apply_by.isoformat() if o.apply_by else None,
                "already_responded": o.viewer_responded,
            }
            for o in found
        ],
        "note": "Listings are posted by members, not VYRA. Never promise the user a role or payment.",
    }


def get_my_profile(ctx):
    from apps.posts.models import Post
    from apps.social_graph.models import Follow

    user = ctx["user"]
    accepted = Follow.objects.filter(status=Follow.Status.ACCEPTED)
    return {
        "username": user.username,
        "bio": _untrusted(user.bio),
        "is_private": user.is_private,
        "followers": accepted.filter(following=user).count(),
        "following": accepted.filter(follower=user).count(),
        "posts": Post.objects.filter(author=user, kind=Post.Kind.POST).count(),
        "reels": Post.objects.filter(author=user, kind=Post.Kind.REEL).count(),
    }


def propose_post(ctx, caption, visibility):
    caption = caption.strip()
    if not caption or len(caption) > 2200:
        raise ToolError("Caption must be 1-2200 characters.")
    return _propose(ctx, AuriAction.Kind.CREATE_POST, {"caption": caption, "visibility": visibility}, "Publish a post")


def propose_message(ctx, username, body):
    body = body.strip()
    if not body or len(body) > 1000:
        raise ToolError("Message must be 1-1000 characters.")
    target = _find_user(ctx["user"], username)
    return _propose(
        ctx, AuriAction.Kind.SEND_MESSAGE, {"username": target.username, "body": body}, f"Message @{target.username}"
    )


def propose_follow(ctx, username):
    target = _find_user(ctx["user"], username)
    return _propose(ctx, AuriAction.Kind.FOLLOW_USER, {"username": target.username}, f"Follow @{target.username}")


def propose_mission(ctx, slug):
    from apps.missions.models import MissionEnrollment, MissionTemplate

    template = MissionTemplate.objects.filter(slug=slug, is_active=True).first()
    if template is None:
        raise ToolError("Unknown mission. Use list_missions for valid slugs.")
    if MissionEnrollment.objects.filter(user=ctx["user"], template=template, status__in=["active", "paused"]).exists():
        raise ToolError("The user is already on this mission.")
    # The names go along so the app can show what is being confirmed; doing it only needs the ids.
    return _propose(
        ctx, AuriAction.Kind.JOIN_MISSION, {"slug": slug, "title": template.title}, f"Start mission: {template.title}"
    )


def propose_join_community(ctx, slug):
    from apps.communities.selectors import communities_for

    community = communities_for(ctx["user"]).filter(slug=slug.strip().lower()).first()
    if community is None:
        raise ToolError("Unknown community. Use search_communities for valid slugs.")
    if community.viewer_status in ("active", "pending"):
        raise ToolError("The user is already a member or has asked to join.")
    if community.viewer_status == "banned":
        raise ToolError("The user can't join this community.")
    verb = "Ask to join" if community.visibility != "public" else "Join"
    return _propose(
        ctx,
        AuriAction.Kind.JOIN_COMMUNITY,
        {"slug": community.slug, "name": community.name},
        f"{verb} {community.name}",
    )


def propose_opportunity_response(ctx, opportunity_id, message):
    from apps.opportunities.selectors import visible_opportunities

    message = message.strip()
    if len(message) > 1000:
        raise ToolError("Message must be at most 1000 characters.")
    opp = visible_opportunities(ctx["user"]).filter(pk=_uuid(opportunity_id, "opportunity")).first()
    if opp is None or opp.status != "open":
        raise ToolError("This opportunity isn't open. Use search_opportunities.")
    if opp.organizer_id == ctx["user"].pk:
        raise ToolError("This is the user's own listing.")
    if opp.viewer_responded:
        raise ToolError("The user already responded to this listing.")
    return _propose(
        ctx,
        AuriAction.Kind.RESPOND_OPPORTUNITY,
        {"opportunity_id": str(opp.pk), "title": opp.title, "message": message},
        f"Respond to: {opp.title[:80]}",
    )


def propose_share_post(ctx, post_id, username, note):
    from apps.posts.selectors import get_visible_post_or_none

    note = note.strip()
    if len(note) > 1000:
        raise ToolError("Note must be at most 1000 characters.")
    post = get_visible_post_or_none(ctx["user"], _uuid(post_id, "post"))
    if post is None:
        raise ToolError("Post not found.")
    target = _find_user(ctx["user"], username)
    return _propose(
        ctx,
        AuriAction.Kind.SHARE_POST,
        {"post_id": str(post.pk), "username": target.username, "body": note},
        f"Share @{post.author.username}'s post with @{target.username}",
    )


EXECUTORS = {
    "search_public_posts": search_public_posts,
    "trending_topics": trending_topics,
    "list_missions": list_missions,
    "get_my_profile": get_my_profile,
    "propose_post": propose_post,
    "propose_message": propose_message,
    "propose_follow": propose_follow,
    "propose_mission": propose_mission,
    "search_communities": search_communities,
    "search_opportunities": search_opportunities,
    "propose_join_community": propose_join_community,
    "propose_opportunity_response": propose_opportunity_response,
    "propose_share_post": propose_share_post,
}


def run_tool(ctx, name, data):
    """Returns (content, is_error). Unknown tools and bad input become tool errors, never exceptions."""
    if name not in TOOL_NAMES:
        return json.dumps({"error": "Unknown tool."}), True
    try:
        _validate(name, data)
        return json.dumps(EXECUTORS[name](ctx, **data)), False
    except ToolError as exc:
        return json.dumps({"error": str(exc)}), True
