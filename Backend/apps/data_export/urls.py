from django.urls import path

from . import views

urlpatterns = [
    path("me/export/", views.MyExportView.as_view(), name="my-data-export"),
    path("exports/<str:token>/", views.ExportFileView.as_view(), name="data-export-file"),
]
