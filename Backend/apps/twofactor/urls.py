from django.urls import path

from . import views

auth_urlpatterns = [
    path("2fa/verify/", views.TwoFactorVerifyView.as_view(), name="auth-2fa-verify"),
]

me_urlpatterns = [
    path("2fa/", views.TwoFactorStatusView.as_view(), name="me-2fa"),
    path("2fa/setup/", views.TwoFactorSetupView.as_view(), name="me-2fa-setup"),
    path("2fa/confirm/", views.TwoFactorConfirmView.as_view(), name="me-2fa-confirm"),
    path("2fa/disable/", views.TwoFactorDisableView.as_view(), name="me-2fa-disable"),
    path("2fa/recovery-codes/", views.RecoveryCodesView.as_view(), name="me-2fa-recovery-codes"),
]
