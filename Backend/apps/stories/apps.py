from django.apps import AppConfig


class StoriesConfig(AppConfig):
    name = "apps.stories"
    label = "stories"
    verbose_name = "Stories"

    def ready(self):
        from . import deletion, signals  # noqa: F401  (file cleanup; counter repair on account deletion)
