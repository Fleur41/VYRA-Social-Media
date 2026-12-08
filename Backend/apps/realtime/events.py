"""
Server -> client event fan-out. Each connected user joins the group
`user.<id>`; services call `send_to_users` after their DB transaction commits.

Event envelope sent to clients:  {"type": "<event name>", "data": {...}}
"""

import json

from asgiref.sync import async_to_sync
from channels.layers import get_channel_layer
from django.db import transaction
from rest_framework.utils.encoders import JSONEncoder


def user_group(user_id):
    return f"user.{user_id}"


def send_to_users(user_ids, event_type, data):
    """Deliver an event to every socket of the given users (after commit)."""
    user_ids = [str(u) for u in user_ids]
    # Redis carries only plain values: ids and times inside `data` become text, as in the REST answers.
    data = json.loads(json.dumps(data, cls=JSONEncoder))

    def _send():
        layer = get_channel_layer()
        if layer is None:
            return
        for uid in user_ids:
            async_to_sync(layer.group_send)(user_group(uid), {"type": "vyra.event", "event": event_type, "data": data})

    transaction.on_commit(_send)
