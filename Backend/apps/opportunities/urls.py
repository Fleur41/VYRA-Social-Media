from django.urls import path

from . import views

o = "opportunities/<uuid:opportunity_id>/"
urlpatterns = [
    path("opportunities/", views.OpportunityListCreateView.as_view(), name="opportunities"),
    path(o, views.OpportunityDetailView.as_view(), name="opportunity-detail"),
    path(o + "close/", views.OpportunityCloseView.as_view(), name="opportunity-close"),
    path(o + "reopen/", views.OpportunityReopenView.as_view(), name="opportunity-reopen"),
    path(o + "save/", views.OpportunitySaveView.as_view(), name="opportunity-save"),
    path(o + "respond/", views.OpportunityRespondView.as_view(), name="opportunity-respond"),
    path(o + "responses/", views.OpportunityResponsesView.as_view(), name="opportunity-responses"),
    path("me/opportunities/", views.MyOpportunitiesView.as_view(), name="my-opportunities"),
    path("me/opportunities/saved/", views.SavedOpportunitiesView.as_view(), name="my-saved-opportunities"),
    path("me/opportunities/responses/", views.MyResponsesView.as_view(), name="my-opportunity-responses"),
]
