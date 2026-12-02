from django.urls import path

from .consumers import VyraConsumer

websocket_urlpatterns = [
    path("ws/", VyraConsumer.as_asgi()),
]
