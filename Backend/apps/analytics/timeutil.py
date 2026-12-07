import datetime as dt

from django.utils import timezone


def today():
    """Analytics days are UTC days."""
    return timezone.now().astimezone(dt.UTC).date()


def day_bounds(day):
    start = dt.datetime.combine(day, dt.time.min, tzinfo=dt.UTC)
    return start, start + dt.timedelta(days=1)
