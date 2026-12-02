from django.apps import AppConfig


class CallsConfig(AppConfig):
    name = "apps.calls"
    label = "calls"
    verbose_name = "Calls"

    def ready(self):
        from . import realtime  # noqa: F401  (registers the call.signal socket action)
