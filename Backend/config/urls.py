"""
VYRA API routes. Every resource lives in its own app under `apps/` and is
mounted here under the versioned prefix /api/v1/. See docs/API.md for the table.
"""

from django.conf import settings
from django.conf.urls.static import static
from django.contrib import admin
from django.urls import include, path
from drf_spectacular.views import SpectacularAPIView, SpectacularSwaggerView

from apps.accounts import urls as accounts_urls
from apps.accounts import web as account_web
from apps.activity import urls as activity_urls
from apps.highlights import urls as highlights_urls
from apps.interactions import urls as interactions_urls
from apps.legal import urls as legal_urls
from apps.posts import urls as posts_urls
from apps.recommendations import urls as recommendations_urls
from apps.social_graph import urls as social_graph_urls
from apps.social_login import urls as social_login_urls
from apps.stories import urls as stories_urls
from apps.support import urls as support_urls
from apps.tagging import urls as tagging_urls
from apps.twofactor import urls as twofactor_urls
from apps.twofactor import web as twofactor_web
from common import health
from common.observability import metrics_view

# /api/v1/users/<username>/... — profile-scoped endpoints from several apps
user_scoped = (
    social_graph_urls.user_urlpatterns
    + posts_urls.user_urlpatterns
    + stories_urls.user_urlpatterns
    + tagging_urls.user_urlpatterns
    + highlights_urls.user_urlpatterns
)

# /api/v1/me/... — current-user endpoints from several apps
me_scoped = (
    accounts_urls.account_urlpatterns
    + social_graph_urls.me_urlpatterns
    + posts_urls.me_urlpatterns
    + interactions_urls.me_urlpatterns
    + tagging_urls.me_urlpatterns
    + recommendations_urls.me_urlpatterns
    + highlights_urls.me_urlpatterns
    + activity_urls.me_urlpatterns
    + legal_urls.me_urlpatterns
    + support_urls.me_urlpatterns
    + twofactor_urls.me_urlpatterns
    + social_login_urls.me_urlpatterns
)

api_v1 = [
    path("health/live/", health.liveness, name="health-live"),
    path("health/ready/", health.readiness, name="health-ready"),
    path("auth/", include(accounts_urls.auth_urlpatterns)),
    path("auth/", include(twofactor_urls.auth_urlpatterns)),
    path("auth/", include(social_login_urls.auth_urlpatterns)),
    path("me/", include(me_scoped)),
    path("users/", include(accounts_urls.user_urlpatterns[:1])),
    path("users/<str:username>/", include(accounts_urls.user_urlpatterns[1:])),
    path("users/<str:username>/", include(user_scoped)),
    path("", include("apps.posts.urls")),
    path("", include("apps.interactions.urls")),
    path("", include("apps.notifications.urls")),
    path("", include("apps.moderation.urls")),
    path("", include("apps.reels.urls")),
    path("", include("apps.stories.urls")),
    path("", include("apps.translation.urls")),
    path("", include("apps.downloads.urls")),
    path("", include("apps.visual_search.urls")),
    path("", include("apps.messaging.urls")),
    path("", include("apps.calls.urls")),
    path("", include("apps.missions.urls")),
    path("", include("apps.auri.urls")),
    path("", include("apps.communities.urls")),
    path("", include("apps.opportunities.urls")),
    path("", include("apps.live.urls")),
    path("", include("apps.analytics.urls")),
    path("", include("apps.data_export.urls")),
    path("", include("apps.search.urls")),
    path("", include("apps.tagging.urls")),
    path("", include("apps.recommendations.urls")),
    path("", include("apps.highlights.urls")),
    path("", include("apps.insights.urls")),
    path("", include("apps.legal.urls")),
    path("", include("apps.support.urls")),
    path("schema/", SpectacularAPIView.as_view(), name="schema"),
    path("docs/", SpectacularSwaggerView.as_view(url_name="schema"), name="docs"),
]

urlpatterns = [
    path("metrics", metrics_view, name="metrics"),
    path("account/delete/", account_web.delete_account_page, name="web-account-delete"),
    path("account/verify-email/", account_web.verify_email_page, name="web-verify-email"),
    path("account/reset-password/", account_web.reset_password_page, name="web-reset-password"),
    path(f"{settings.ADMIN_URL}2fa/", twofactor_web.admin_two_factor, name="admin-two-factor"),
    path(settings.ADMIN_URL, admin.site.urls),
    path("api/v1/", include(api_v1)),
]

if settings.DEBUG:
    urlpatterns += static(settings.MEDIA_URL, document_root=settings.MEDIA_ROOT)
