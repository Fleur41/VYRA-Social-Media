from django.apps import AppConfig


class SupportConfig(AppConfig):
    name = "apps.support"
    label = "support"
    verbose_name = "Report a problem"

    def ready(self):
        from . import signals  # noqa: F401
