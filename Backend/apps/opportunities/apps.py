from django.apps import AppConfig


class OpportunitiesConfig(AppConfig):
    name = "apps.opportunities"
    label = "opportunities"
    verbose_name = "Opportunities and events"

    def ready(self):
        from . import deletion  # noqa: F401  (counter repair on account deletion)
