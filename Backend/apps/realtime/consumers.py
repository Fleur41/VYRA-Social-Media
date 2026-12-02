import time

from channels.generic.websocket import AsyncJsonWebsocketConsumer

from .events import user_group

# Close codes (4000-4999 are application-defined)
CLOSE_UNAUTHENTICATED = 4401
CLOSE_TOKEN_EXPIRED = 4403


class VyraConsumer(AsyncJsonWebsocketConsumer):
    """
    One socket per app session. Server pushes events (messages, reactions,
    receipts, typing, call signaling). Clients send small JSON actions:

        {"action": "ping"}
        {"action": "typing", "conversation_id": "...", "is_typing": true}
        {"action": "call.signal", "call_id": "...", "to": "<user id>", "signal": {...}}

    Writes that need durability (sending a message) go through the REST API,
    which gives idempotency, validation and retries; the socket is for delivery.
    """

    handlers = {}  # action name -> async callable(consumer, content); filled by other apps

    async def connect(self):
        user = self.scope.get("user")
        if not user or not user.is_authenticated:
            await self.close(code=CLOSE_UNAUTHENTICATED)
            return
        self.user = user
        self.group = user_group(user.pk)
        await self.channel_layer.group_add(self.group, self.channel_name)
        await self.accept()
        await self.send_json({"type": "connected", "data": {"user_id": str(user.pk)}})

    async def disconnect(self, code):
        if hasattr(self, "group"):
            await self.channel_layer.group_discard(self.group, self.channel_name)

    def _token_expired(self):
        exp = self.scope.get("token_exp")
        return exp is not None and exp < time.time()

    async def receive_json(self, content, **kwargs):
        if self._token_expired():
            await self.close(code=CLOSE_TOKEN_EXPIRED)  # client refreshes the token and reconnects
            return
        action = content.get("action") if isinstance(content, dict) else None
        if action == "ping":
            await self.send_json({"type": "pong", "data": {}})
            return
        handler = self.handlers.get(action)
        if handler is None:
            await self.send_json({"type": "error", "data": {"code": "unknown_action", "action": action}})
            return
        await handler(self, content)

    async def vyra_event(self, message):
        if self._token_expired():
            await self.close(code=CLOSE_TOKEN_EXPIRED)
            return
        await self.send_json({"type": message["event"], "data": message["data"]})


def register_action(name):
    """Decorator for other apps to add client actions (keeps apps decoupled)."""

    def deco(fn):
        VyraConsumer.handlers[name] = fn
        return fn

    return deco
