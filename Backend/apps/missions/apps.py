from django.apps import AppConfig


class MissionsConfig(AppConfig):
    name = "apps.missions"
    label = "missions"
    verbose_name = "AURI Missions"

    def ready(self):
        from . import signals  # noqa: F401  (progress from real activity)
