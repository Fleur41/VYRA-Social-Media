"""Starter Explore tabs. Staff edit them in the admin; this only adds missing ones."""

from django.db import migrations

TOPICS = [
    ("music", "Music", ["music", "newmusic", "afrobeats", "amapiano", "hiphop", "gospel", "bongo", "singing", "producer", "beats"]),
    ("gaming", "Gaming", ["gaming", "gamer", "esports", "fifa", "mobilegaming", "streamer", "gameplay"]),
    ("tech", "Tech", ["tech", "techtips", "coding", "programming", "android", "ai", "developer", "startup"]),
    ("travel", "Travel", ["travel", "wanderlust", "safari", "explore", "travelgram", "adventure"]),
    ("fitness", "Fitness", ["fitness", "workout", "gym", "running", "health", "yoga"]),
    ("food", "Food", ["food", "foodie", "recipes", "cooking", "streetfood"]),
    ("art", "Art & design", ["art", "design", "illustration", "photography", "digitalart"]),
    ("learning", "Learning", ["learning", "education", "studytips", "languages", "books"]),
    ("sports", "Sports", ["sports", "football", "athletics", "basketball", "rugby"]),
    ("fashion", "Fashion", ["fashion", "style", "ootd", "streetwear"]),
]


def seed(apps, schema_editor):
    Topic = apps.get_model("search", "Topic")
    for position, (slug, name, tags) in enumerate(TOPICS):
        Topic.objects.get_or_create(slug=slug, defaults={"name": name, "hashtags": sorted(tags), "position": position})


class Migration(migrations.Migration):
    dependencies = [("search", "0002_trigram_indexes")]

    operations = [migrations.RunPython(seed, migrations.RunPython.noop)]
