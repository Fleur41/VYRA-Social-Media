import datetime as dt

from django.core.management.base import BaseCommand, CommandError

from apps.analytics import rollup
from apps.analytics.timeutil import today


class Command(BaseCommand):
    help = "Recompute the daily analytics roll-up for one day or a range (UTC). Defaults to yesterday."

    def add_arguments(self, parser):
        parser.add_argument("--date", help="YYYY-MM-DD (start of the range with --until)")
        parser.add_argument("--until", help="YYYY-MM-DD, inclusive")

    def handle(self, *args, date=None, until=None, **options):
        try:
            start = dt.date.fromisoformat(date) if date else today() - dt.timedelta(days=1)
            end = dt.date.fromisoformat(until) if until else start
        except ValueError as exc:
            raise CommandError(str(exc)) from exc
        if end < start or (end - start).days > 366:
            raise CommandError("Give a range of at most 367 days, oldest first.")
        if end >= today():
            raise CommandError("Only finished days can be rolled up (before today, UTC).")
        day = start
        while day <= end:
            rollup.run(day)
            self.stdout.write(f"{day}: done")
            day += dt.timedelta(days=1)
