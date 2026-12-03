from celery import shared_task

from . import services
from .models import DataExport


@shared_task(time_limit=60 * 30, soft_time_limit=60 * 25)
def build_export(export_id):
    export = DataExport.objects.select_related("user").filter(pk=export_id, status=DataExport.Status.PENDING).first()
    if export is None:
        return None
    return services.build(export).status


@shared_task
def expire_data_exports():
    return services.expire_old()
