from django.apps import AppConfig


class MessagingConfig(AppConfig):
    name = "apps.messaging"
    label = "messaging"
    verbose_name = "Messaging"

    def ready(self):
        from . import realtime, signals  # noqa: F401  (socket actions, file cleanup)
