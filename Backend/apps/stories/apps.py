from django.apps import AppConfig


class StoriesConfig(AppConfig):
    name = "apps.stories"
    label = "stories"
    verbose_name = "Stories"

    def ready(self):
        from . import signals  # noqa: F401
