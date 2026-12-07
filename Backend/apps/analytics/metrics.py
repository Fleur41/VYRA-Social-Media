"""
The metrics VYRA counts, and where each comes from (ADR-047).

- "rollup" metrics are counted once a day from tables that already exist (posts, messages...),
  shortly after midnight UTC, for the day before. Rows deleted before then aren't counted.
- "counter" metrics have no table to count from, so they're counted live in the cache and
  copied into DailyMetric every few minutes.

Adding a metric: add it here, then either a query in rollup.py or a `counters.count()` call.
"""

from dataclasses import dataclass, field


@dataclass(frozen=True)
class Metric:
    name: str
    description: str
    source: str  # "rollup" or "counter"
    dimensions: tuple = field(default=())  # breakdown values besides the total ("")


PLATFORMS = ("android", "ios", "web", "other")

METRICS = {
    m.name: m
    for m in [
        # Live counters
        Metric("active_users", "People who used VYRA that day (signed in or renewed a session)", "counter", PLATFORMS),
        Metric("translations", "Translations people asked for", "counter"),
        Metric("visual_searches", "Find-similar searches", "counter", ("post", "image")),
        Metric("social_sign_ins", "Sign-ins and sign-ups with Google or Apple", "counter", ("google", "apple")),
        Metric("account_deletions", "Accounts deleted", "counter"),
        # Daily roll-ups from existing tables
        Metric("signups", "New accounts", "rollup"),
        Metric("logins", "Successful sign-ins", "rollup"),
        Metric("posts_created", "Posts and reels published", "rollup", ("post", "reel")),
        Metric("stories_created", "Stories posted", "rollup"),
        Metric("comments_created", "Comments on posts", "rollup"),
        Metric("likes", "Likes on posts", "rollup"),
        Metric("follows", "Follows and follow requests", "rollup"),
        Metric("messages_sent", "Chat messages sent", "rollup"),
        Metric("post_shares", "Posts shared (in chats or through the share sheet)", "rollup"),
        Metric("downloads", "Authorized downloads", "rollup", ("media", "audio")),
        Metric("communities_created", "Communities created", "rollup"),
        Metric("community_posts_created", "Posts in communities", "rollup"),
        Metric("opportunities_created", "Opportunity listings posted", "rollup"),
        Metric("opportunity_responses", "Responses to opportunity listings", "rollup"),
        Metric("lives_started", "Live streams started", "rollup"),
        Metric("auri_requests", "AURI requests (chat turns and tools)", "rollup"),
        Metric("auri_tokens", "AURI tokens used, for cost tracking", "rollup", ("input", "output")),
        Metric("auri_actions_confirmed", "AURI drafts people confirmed", "rollup"),
        Metric("reports_filed", "Reports filed for moderation", "rollup"),
        Metric("spam_writes_stopped", "Writes stopped by the anti-spam checks", "rollup"),
        Metric("problem_reports", "Problems people reported to support", "rollup"),
    ]
}


def dimensions(metric):
    return ("",) + METRICS[metric].dimensions
