from django.urls import path

from . import views

# Mounted under /api/v1/auth/
auth_urlpatterns = [
    path("social/providers/", views.SocialProvidersView.as_view(), name="auth-social-providers"),
    path("social/<str:provider>/", views.SocialSignInView.as_view(), name="auth-social"),
]

# Mounted under /api/v1/me/
me_urlpatterns = [
    path("social-accounts/", views.MySocialAccountsView.as_view(), name="me-social-accounts"),
    path("social-accounts/<str:provider>/", views.MySocialAccountView.as_view(), name="me-social-account"),
]
