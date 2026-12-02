"""Starter AURI Missions. Editable afterwards in the admin."""

from django.db import migrations

MISSIONS = [
    {
        "slug": "first-reel-7-days",
        "title": "Create your first Reel in 7 days",
        "summary": "Go from idea to a published Reel in one week.",
        "goal": "Publish your first Reel and share a behind-the-scenes Story about it.",
        "category": "create",
        "duration_days": 7,
        "interest_tags": ["video", "creator", "reels", "content", "filmmaking"],
        "reward_badge": "First Reel",
        "reward_points": 100,
        "steps": [
            ("Pick one idea you can film in under a minute", "Ask AURI for ideas if you're stuck.", "manual", 1),
            ("Share a Story teasing what you're making", "", "create_story", 1),
            ("Publish your Reel", "Keep it short: 15-30 seconds works well.", "create_reel", 1),
        ],
    },
    {
        "slug": "learn-basic-editing",
        "title": "Learn basic editing",
        "summary": "Trim, caption and add music like a pro.",
        "goal": "Learn the core edits and use them in two posts.",
        "category": "learn",
        "duration_days": 10,
        "interest_tags": ["editing", "video", "photography", "design", "creator"],
        "reward_badge": "Editor",
        "reward_points": 120,
        "steps": [
            ("Learn cutting and trimming", "Practice cutting a clip down to the best 10 seconds.", "manual", 1),
            ("Learn on-screen captions", "Captions make videos accessible and easier to follow.", "manual", 1),
            ("Publish two edited posts or reels", "", "create_post", 2),
        ],
    },
    {
        "slug": "practice-a-language",
        "title": "Practice a language",
        "summary": "Use a new language with real people for two weeks.",
        "goal": "Post in the language you're learning and talk with a native speaker.",
        "category": "language",
        "duration_days": 14,
        "interest_tags": ["languages", "travel", "culture", "learning", "education"],
        "reward_badge": "Polyglot",
        "reward_points": 150,
        "steps": [
            ("Set a daily 10-minute practice time", "Turn on mission reminders to keep the streak.", "manual", 1),
            ("Follow 3 accounts that post in that language", "", "follow_accounts", 3),
            ("Write a post in the language you're learning", "", "create_post", 1),
            ("Start a conversation with a native speaker", "Be kind and say you're learning.", "start_conversation", 1),
        ],
    },
    {
        "slug": "find-collaborators",
        "title": "Find collaborators",
        "summary": "Meet people to build something with.",
        "goal": "Connect with people who share your goals and start a conversation about collaborating.",
        "category": "community",
        "duration_days": 7,
        "interest_tags": ["music", "tech", "art", "startups", "community", "design"],
        "reward_badge": "Connector",
        "reward_points": 100,
        "steps": [
            ("Describe the project you want help with", "Write it down in two sentences.", "manual", 1),
            ("Follow 5 people working on similar things", "", "follow_accounts", 5),
            ("Post a call for collaborators", "Say what you need and what you offer.", "create_post", 1),
            ("Message a potential collaborator", "", "start_conversation", 1),
        ],
    },
    {
        "slug": "build-a-portfolio",
        "title": "Build a portfolio",
        "summary": "Show your best work in one place.",
        "goal": "Curate and publish three pieces that show what you can do.",
        "category": "career",
        "duration_days": 21,
        "interest_tags": ["career", "design", "photography", "art", "writing", "tech"],
        "reward_badge": "Portfolio",
        "reward_points": 200,
        "steps": [
            ("Choose your three best pieces", "Pick work that shows range and the skills you want to be hired for.", "manual", 1),
            ("Update your bio to say what you do", "", "manual", 1),
            ("Publish your three portfolio pieces", "Add alt text so everyone can enjoy them.", "create_post", 3),
        ],
    },
]


def seed(apps, schema_editor):
    Template = apps.get_model("missions", "MissionTemplate")
    Step = apps.get_model("missions", "MissionStep")
    for position, data in enumerate(MISSIONS):
        data = dict(data)
        steps = data.pop("steps")
        template, created = Template.objects.get_or_create(slug=data["slug"], defaults={**data, "position": position})
        if created:
            for i, (title, description, kind, target) in enumerate(steps, start=1):
                Step.objects.create(
                    template=template, position=i, title=title, description=description, kind=kind, target_count=target
                )


def unseed(apps, schema_editor):
    apps.get_model("missions", "MissionTemplate").objects.filter(
        slug__in=[m["slug"] for m in MISSIONS], enrollments__isnull=True
    ).delete()


class Migration(migrations.Migration):
    dependencies = [("missions", "0001_initial")]
    operations = [migrations.RunPython(seed, unseed)]
