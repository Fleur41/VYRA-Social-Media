from django.apps import AppConfig


class ReelsConfig(AppConfig):
    name = "apps.reels"
    label = "reels"
    verbose_name = "Reels"

    def ready(self):
        from . import deletion, signals  # noqa: F401  (file cleanup; counter repair on account deletion)
