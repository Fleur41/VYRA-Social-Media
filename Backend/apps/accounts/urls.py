from django.urls import path

from . import views

auth_urlpatterns = [
    path("register/", views.RegisterView.as_view(), name="auth-register"),
    path("login/", views.LoginView.as_view(), name="auth-login"),
    path("token/refresh/", views.RefreshView.as_view(), name="auth-refresh"),
    path("logout/", views.LogoutView.as_view(), name="auth-logout"),
    path("logout-all/", views.LogoutAllView.as_view(), name="auth-logout-all"),
    path("password/change/", views.PasswordChangeView.as_view(), name="auth-password-change"),
    path("password/reset/", views.PasswordResetRequestView.as_view(), name="auth-password-reset"),
    path("password/reset/confirm/", views.PasswordResetConfirmView.as_view(), name="auth-password-reset-confirm"),
    path("email/verify/", views.EmailVerifySendView.as_view(), name="auth-email-verify"),
    path("email/verify/confirm/", views.EmailVerifyConfirmView.as_view(), name="auth-email-verify-confirm"),
]

account_urlpatterns = [
    path("", views.MeView.as_view(), name="me"),
    path("avatar/", views.AvatarView.as_view(), name="me-avatar"),
    path("settings/", views.SettingsView.as_view(), name="me-settings"),
    path("security-events/", views.SecurityEventListView.as_view(), name="me-security-events"),
    path("sessions/", views.SessionListView.as_view(), name="me-sessions"),
    path("sessions/<uuid:session_id>/", views.SessionDetailView.as_view(), name="me-session"),
    path("email/", views.EmailView.as_view(), name="me-email"),
    path("email/resend/", views.EmailResendView.as_view(), name="me-email-resend"),
    path("delete/", views.AccountDeleteView.as_view(), name="me-delete"),
]

user_urlpatterns = [
    path("", views.UserSearchView.as_view(), name="user-search"),
    path("", views.ProfileView.as_view(), name="user-profile"),
]
