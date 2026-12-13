# ========================================================================
# LIVE CONNECTION (WEBSOCKET) START
# ========================================================================
"""The single WebSocket each signed-in device keeps open.

The socket joins only its own user's group; the server decides what is sent there, so
a client cannot subscribe to another business's records. Clients may send pings,
delivery and read receipts, and typing signals for conversations they can access.
"""

from channels.db import database_sync_to_async
from channels.generic.websocket import AsyncJsonWebsocketConsumer
from django.utils import timezone
from rest_framework.exceptions import APIException

from core.api import iso
from core.realtime import user_group

UNAUTHORISED = 4401


class EventsConsumer(AsyncJsonWebsocketConsumer):
    async def connect(self):
        user = self.scope.get("user")
        if user is None or not user.is_authenticated:
            await self.close(code=UNAUTHORISED)
            return
        self.user = user
        self.group = user_group(user.id)
        await self.channel_layer.group_add(self.group, self.channel_name)
        await self.accept()
        await self.send_json({"kind": "hello", "payload": {"user": user.id, "server_time": iso(timezone.now())}})

    async def disconnect(self, code):
        if getattr(self, "group", None):
            await self.channel_layer.group_discard(self.group, self.channel_name)

    async def receive_json(self, content, **kwargs):
        if not isinstance(content, dict):
            return
        kind = content.get("type")
        if kind == "ping":
            await self.send_json({"kind": "pong", "payload": {"server_time": iso(timezone.now())}})
        elif kind in ("delivered", "read"):
            result = await self._mark(content.get("thread"), content.get("up_to"), kind == "read")
            if result is None:
                await self.send_json({"kind": "error", "payload": {"detail": "Conversation not found."}})
        elif kind == "typing":
            await self._typing(content.get("thread"))

    async def relay(self, event):
        await self.send_json({"kind": event["kind"], "payload": event["payload"]})

    @database_sync_to_async
    def _mark(self, thread_id, up_to, read):
        from . import services

        try:
            thread, participant = services.thread_for(self.user, thread_id)
            return services.mark(self.user, thread, participant, up_to, read)
        except (APIException, ValueError, TypeError):
            return None

    @database_sync_to_async
    def _typing(self, thread_id):
        from core.realtime import send_to_users

        from . import services

        try:
            thread, _ = services.thread_for(self.user, thread_id)
        except (APIException, ValueError, TypeError):
            return
        others = [u for u in services.recipient_ids(thread) if u != self.user.id]
        from django.db import transaction

        with transaction.atomic():
            send_to_users(others, "thread.typing", {"thread": thread.id, "user": {"id": self.user.id, "name": self.user.label}})

# ========================================================================
# LIVE CONNECTION (WEBSOCKET) END
# ========================================================================
