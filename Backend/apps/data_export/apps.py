from django.apps import AppConfig


class DataExportConfig(AppConfig):
    name = "apps.data_export"
    label = "data_export"
    verbose_name = "Data export"

    def ready(self):
        from . import signals  # noqa: F401  (archive cleanup on delete)
