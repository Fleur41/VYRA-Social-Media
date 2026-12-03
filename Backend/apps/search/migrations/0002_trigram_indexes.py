"""
Typo-tolerant search on PostgreSQL: the pg_trgm extension plus GIN trigram indexes on
the columns search matches against. Skipped on other databases (SQLite in tests).
Managed PostgreSQL services allow pg_trgm; it needs CREATE privilege on the database.
"""

from django.contrib.postgres.operations import TrigramExtension
from django.db import migrations

INDEXES = [
    ("search_post_caption_trgm", "posts_post", "caption"),
    ("search_user_username_trgm", "accounts_user", "username"),
    ("search_user_display_name_trgm", "accounts_user", "display_name"),
    ("search_hashtag_name_trgm", "posts_hashtag", "name"),
    ("search_community_name_trgm", "communities_community", "name"),
]


def create(apps, schema_editor):
    if schema_editor.connection.vendor != "postgresql":
        return
    for name, table, column in INDEXES:
        schema_editor.execute(f'CREATE INDEX IF NOT EXISTS {name} ON {table} USING gin ("{column}" gin_trgm_ops)')


def drop(apps, schema_editor):
    if schema_editor.connection.vendor != "postgresql":
        return
    for name, _, _ in INDEXES:
        schema_editor.execute(f"DROP INDEX IF EXISTS {name}")


class Migration(migrations.Migration):
    dependencies = [
        ("search", "0001_initial"),
        ("posts", "0004_moderation_removed_at"),
        ("accounts", "0006_user_birth_date"),
        ("communities", "0001_initial"),
    ]

    operations = [
        TrigramExtension(),
        migrations.RunPython(create, drop),
    ]
