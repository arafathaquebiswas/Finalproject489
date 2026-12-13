# ========================================================================
# LIVE UPDATES START
# ========================================================================
"""Live updates to signed-in devices over the WebSocket (Django Channels).

Each user's sockets join the group `user.<id>`. Only the server decides which users
receive an event, so a client cannot subscribe to records it may not see.
"""

import logging

from asgiref.sync import async_to_sync
from channels.layers import get_channel_layer
from django.db import transaction

from .api import jsonable

log = logging.getLogger(__name__)


def user_group(user_id: int) -> str:
    return f"user.{user_id}"


def _send(user_ids, kind: str, payload: dict) -> None:
    layer = get_channel_layer()
    if layer is None:
        return
    message = {"type": "relay", "kind": kind, "payload": jsonable(payload)}
    for uid in sorted(set(user_ids)):
        try:
            async_to_sync(layer.group_send)(user_group(uid), message)
        except Exception:  # Redis down: the REST API and inbox still have the data.
            log.warning("Live update %s to user %s could not be sent", kind, uid, exc_info=True)


def send_to_users(user_ids, kind: str, payload: dict) -> None:
    """Send after the current transaction commits, so clients never see uncommitted data."""
    ids = [u for u in user_ids if u]
    if not ids:
        return
    transaction.on_commit(lambda: _send(ids, kind, payload))

# ========================================================================
# LIVE UPDATES END
# ========================================================================
