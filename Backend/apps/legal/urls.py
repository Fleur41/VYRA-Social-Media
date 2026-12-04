from django.urls import path

from . import views

urlpatterns = [
    path("legal/", views.CurrentDocumentsView.as_view(), name="legal-current"),
]

# Mounted under /api/v1/me/
me_urlpatterns = [
    path("legal/", views.MyLegalStatusView.as_view(), name="me-legal"),
    path("legal/accept/", views.AcceptView.as_view(), name="me-legal-accept"),
]
