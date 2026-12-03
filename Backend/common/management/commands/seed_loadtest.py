"""
Create (or remove) synthetic accounts for load testing. Never run against production.

    LOADTEST_PASSWORD=... python manage.py seed_loadtest --users 200 --posts 5
    python manage.py seed_loadtest --delete

Accounts are named loadtest_<n> with @loadtest.invalid emails so they can't receive mail
and are easy to find and remove. Requires DEBUG or --staging.
"""

import os
import random

from django.conf import settings
from django.core.management.base import BaseCommand, CommandError
from django.db import transaction

from apps.accounts.models import User
from apps.accounts.services import delete_account, register_user
from apps.posts.services import create_post
from apps.social_graph.services import follow

PREFIX = "loadtest_"
DOMAIN = "loadtest.invalid"


class Command(BaseCommand):
    help = "Create or delete synthetic load-test accounts, follows and posts (not for production)."

    def add_arguments(self, parser):
        parser.add_argument("--users", type=int, default=100)
        parser.add_argument("--posts", type=int, default=5, help="posts per account")
        parser.add_argument("--follows", type=int, default=20, help="accounts each one follows")
        parser.add_argument("--delete", action="store_true", help="remove every load-test account")
        parser.add_argument("--staging", action="store_true", help="allow with DEBUG off (staging only)")

    def handle(self, *args, users, posts, follows, delete, staging, **options):
        if not settings.DEBUG and not staging:
            raise CommandError("Refusing to run with DEBUG off. Pass --staging on a staging server; never production.")
        if delete:
            accounts = User.objects.filter(username__startswith=PREFIX, email__endswith=f"@{DOMAIN}")
            count = 0
            for user in accounts.iterator():
                delete_account(user)
                count += 1
            self.stdout.write(self.style.SUCCESS(f"Deleted {count} load-test accounts."))
            return
        password = os.environ.get("LOADTEST_PASSWORD")
        if not password or len(password) < 12:
            raise CommandError("Set LOADTEST_PASSWORD (12+ characters); the locustfile signs in with it.")

        # Bandit B311 reviewed: a seeded, repeatable choice of synthetic follows, not security.
        rng = random.Random(7)  # nosec B311
        created = []
        for n in range(1, users + 1):
            username = f"{PREFIX}{n}"
            user = User.objects.filter(username=username).first()
            if user is None:
                with transaction.atomic():
                    user = register_user(username=username, email=f"{username}@{DOMAIN}", password=password)
                    for i in range(posts):
                        create_post(author=user, caption=f"Load test post {i} #loadtest #topic{rng.randint(1, 20)}")
            created.append(user)
        for user in created:
            others = [u for u in created if u.pk != user.pk]
            for target in rng.sample(others, min(follows, len(others))):
                follow(user, target)  # idempotent, so re-runs are safe
        self.stdout.write(self.style.SUCCESS(f"{len(created)} load-test accounts ready ({PREFIX}1..{PREFIX}{users})."))
