from django.apps import AppConfig


class LiveConfig(AppConfig):
    name = "apps.live"
    label = "live"
    verbose_name = "Live"

    def ready(self):
        from . import deletion  # noqa: F401  (counter repair on account deletion)
