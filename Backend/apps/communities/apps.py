from django.apps import AppConfig


class CommunitiesConfig(AppConfig):
    name = "apps.communities"
    label = "communities"
    verbose_name = "Communities"

    def ready(self):
        from . import deletion  # noqa: F401  (counter repair on account deletion)
