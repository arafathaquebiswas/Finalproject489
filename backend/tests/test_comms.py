"""Messaging and calls: idempotent sends, unread counts and receipts, staff-only
internal threads, server-authorised call rooms, missed calls and the WebSocket."""

import datetime as dt
import json

import jwt
import pytest
from asgiref.sync import async_to_sync, sync_to_async
from asgiref.testing import ApplicationCommunicator
from django.conf import settings
from django.core.files.uploadedfile import SimpleUploadedFile
from django.utils import timezone

from comms.calls import expire_ringing
from comms.models import Call, Message
from core.auth import issue_token
from notify.models import Category, Notification

from .helpers import api, build_world, place_order

PNG = b"\x89PNG\r\n\x1a\n" + b"\x00" * 64


class WebsocketCommunicator(ApplicationCommunicator):
    """Minimal WebSocket test client over ASGI (channels.testing needs daphne)."""

    def __init__(self, application, path, headers=None):
        path, _, query = path.partition("?")
        super().__init__(application, {"type": "websocket", "path": path, "query_string": query.encode(), "headers": headers or [], "subprotocols": []})

    async def connect(self, timeout=3):
        await self.send_input({"type": "websocket.connect"})
        response = await self.receive_output(timeout)
        if response["type"] == "websocket.close":
            return False, response.get("code", 1000)
        return True, response.get("subprotocol")

    async def send_json_to(self, data):
        await self.send_input({"type": "websocket.receive", "text": json.dumps(data)})

    async def receive_json_from(self, timeout=3):
        return json.loads((await self.receive_output(timeout))["text"])

    async def disconnect(self, code=1000, timeout=3):
        await self.send_input({"type": "websocket.disconnect", "code": code})
        await self.wait(timeout)


def open_thread(world):
    r = api(world.cust_both).post("/api/v1/threads/", {"business": world.a.id}, format="json")
    assert r.status_code in (200, 201), r.content
    return r.json()


def test_messages_are_stored_once_with_unread_and_receipts(world):
    w = world
    thread = open_thread(w)
    names = {p["user"]["username"] for p in thread["participants"]}
    assert names == {"cust_both", "seller_a1"}  # the buyer and their assigned seller
    cust, seller = api(w.cust_both), api(w.seller_a1)

    first = cust.post(f"/api/v1/threads/{thread['id']}/messages/", {"client_id": "c-1", "body": "Can you ship in May?"}, format="json")
    again = cust.post(f"/api/v1/threads/{thread['id']}/messages/", {"client_id": "c-1", "body": "Can you ship in May?"}, format="json")
    assert (first.status_code, again.status_code) == (201, 200)
    assert first.json()["id"] == again.json()["id"]
    assert first.json()["status"] == "sent"
    assert Message.objects.filter(thread_id=thread["id"], kind="TEXT").count() == 1
    assert Notification.objects.filter(recipient=w.seller_a1, category=Category.MESSAGES).count() == 1

    listing = seller.get("/api/v1/threads/").json()
    row = next(t for t in listing["results"] if t["id"] == thread["id"])
    assert row["unread"] == 1 and listing["unread_total"] == 1

    mid = first.json()["id"]
    seller.post(f"/api/v1/threads/{thread['id']}/receipts/", {"up_to": mid, "read": False}, format="json")
    assert cust.get(f"/api/v1/threads/{thread['id']}/messages/").json()["results"][-1]["status"] == "delivered"
    seller.post(f"/api/v1/threads/{thread['id']}/receipts/", {"up_to": mid, "read": True}, format="json")
    assert cust.get(f"/api/v1/threads/{thread['id']}/messages/").json()["results"][-1]["status"] == "read"
    assert next(t for t in seller.get("/api/v1/threads/").json()["results"] if t["id"] == thread["id"])["unread"] == 0
    # Markers never move backwards.
    r = seller.post(f"/api/v1/threads/{thread['id']}/receipts/", {"up_to": 0, "read": True}, format="json")
    assert r.json()["read_up_to"] == mid


def test_attachments_follow_thread_access(world):
    w = world
    thread = open_thread(w)
    cust = api(w.cust_both)
    up = cust.post("/api/v1/files/", {"purpose": "MESSAGE", "business": w.a.id, "file": SimpleUploadedFile("spec.png", PNG)}, format="multipart")
    assert up.status_code == 201, up.content
    r = cust.post(f"/api/v1/threads/{thread['id']}/messages/", {"client_id": "c-2", "attachment": up.json()["id"]}, format="json")
    assert r.status_code == 201, r.content
    fid = r.json()["attachment"]["id"]
    assert api(w.seller_a1).get(f"/api/v1/files/{fid}/").status_code == 200
    assert api(w.seller_b).get(f"/api/v1/files/{fid}/").status_code == 404
    assert api(w.cust_a).get(f"/api/v1/files/{fid}/").status_code == 404
    assert api(w.ops_a).get(f"/api/v1/files/{fid}/").status_code == 404  # no sales rights


def test_order_messages_link_to_the_order(world):
    w = world
    order = place_order(w.cust_both, w.a, w.polo, 20, "450")
    t = api(w.cust_both).post(f"/api/v1/orders/{order['id']}/thread/").json()
    assert t["order"]["id"] == order["id"]
    m = api(w.seller_a1).post(f"/api/v1/threads/{t['id']}/messages/", {"client_id": "s-1", "body": "Confirmed fabric"}, format="json").json()
    assert m["order"]["number"] == order["number"]
    # Opening it again returns the same conversation.
    assert api(w.seller_a1).post(f"/api/v1/orders/{order['id']}/thread/").json()["id"] == t["id"]


def test_internal_threads_are_staff_only(world):
    w = world
    holder = api(w.holder_a)
    r = holder.post("/api/v1/threads/", {"kind": "INTERNAL", "business": w.a.id, "title": "Cutting plan", "members": [w.cust_both.id]}, format="json")
    assert r.status_code == 400
    r = holder.post("/api/v1/threads/", {"kind": "INTERNAL", "business": w.a.id, "title": "Cutting plan", "members": [w.seller_b.id]}, format="json")
    assert r.status_code == 400
    r = holder.post("/api/v1/threads/", {"kind": "INTERNAL", "business": w.a.id, "title": "Cutting plan", "members": [w.ops_a.id]}, format="json")
    assert r.status_code == 201, r.content
    tid = r.json()["id"]
    assert api(w.ops_a).get(f"/api/v1/threads/{tid}/").status_code == 200
    assert api(w.seller_a2).get(f"/api/v1/threads/{tid}/").status_code == 404  # same business, not a member
    assert api(w.cust_both).post("/api/v1/threads/", {"kind": "INTERNAL", "business": w.a.id, "title": "x"}, format="json").status_code == 400


def test_calls_are_authorised_by_the_server(world):
    w = world
    thread = open_thread(w)
    seller, cust = api(w.seller_a1), api(w.cust_both)
    r = seller.post("/api/v1/calls/", {"thread": thread["id"], "kind": "VIDEO", "client_key": "call-1"}, format="json")
    assert r.status_code == 201, r.content
    call = r.json()
    assert call["status"] == "RINGING"
    claims = jwt.decode(call["connection"]["token"], settings.LIVEKIT_API_SECRET, algorithms=["HS256"])
    room = claims["video"]["room"]
    assert claims["sub"] == f"user-{w.seller_a1.id}" and claims["video"]["roomJoin"] is True
    # Repeated tap: same call.
    assert seller.post("/api/v1/calls/", {"thread": thread["id"], "kind": "VIDEO", "client_key": "call-1"}, format="json").json()["id"] == call["id"]
    assert Notification.objects.filter(recipient=w.cust_both, category=Category.CALLS).count() == 1

    # Someone who can read the thread but was not invited still gets no token.
    assert api(w.seller_a2).post(f"/api/v1/calls/{call['id']}/accept/").status_code == 404
    assert api(w.seller_b).post(f"/api/v1/calls/{call['id']}/token/").status_code == 404

    r = cust.post(f"/api/v1/calls/{call['id']}/accept/")
    assert r.status_code == 200, r.content
    assert r.json()["status"] == "ACTIVE"
    cust_claims = jwt.decode(r.json()["connection"]["token"], settings.LIVEKIT_API_SECRET, algorithms=["HS256"])
    assert cust_claims["video"]["room"] == room and cust_claims["sub"] == f"user-{w.cust_both.id}"
    # Reconnect: a fresh token for the same room.
    r = cust.post(f"/api/v1/calls/{call['id']}/token/")
    assert r.status_code == 200 and jwt.decode(r.json()["token"], settings.LIVEKIT_API_SECRET, algorithms=["HS256"])["video"]["room"] == room

    r = seller.post(f"/api/v1/calls/{call['id']}/leave/", {"end_for_all": True}, format="json")
    assert r.json()["status"] == "ENDED"
    assert cust.post(f"/api/v1/calls/{call['id']}/token/").status_code == 409
    assert Message.objects.filter(thread_id=thread["id"], kind="CALL", body__startswith="Call ended").exists()


def test_unanswered_and_declined_calls(world):
    w = world
    thread = open_thread(w)
    seller = api(w.seller_a1)
    call = seller.post("/api/v1/calls/", {"thread": thread["id"], "kind": "AUDIO"}, format="json").json()
    assert expire_ringing(timezone.now()) == 0  # still ringing
    assert expire_ringing(timezone.now() + dt.timedelta(seconds=settings.CALL_RING_SECONDS + 1)) == 1
    assert Call.objects.get(pk=call["id"]).status == "MISSED"
    assert Notification.objects.filter(recipient=w.cust_both, title__startswith="Missed").count() == 1
    assert expire_ringing(timezone.now() + dt.timedelta(minutes=5)) == 0  # never twice

    call = seller.post("/api/v1/calls/", {"thread": thread["id"], "kind": "AUDIO"}, format="json").json()
    r = api(w.cust_both).post(f"/api/v1/calls/{call['id']}/decline/")
    assert r.json()["status"] == "DECLINED"


@pytest.mark.django_db(transaction=True)
def test_websocket_requires_sign_in_and_delivers_live_events():
    from config.asgi import application

    w = build_world()
    thread_id = api(w.cust_both).post("/api/v1/threads/", {"business": w.a.id}, format="json").json()["id"]
    token = issue_token(w.seller_a1, "ws")

    def send_message():
        return api(w.cust_both).post(f"/api/v1/threads/{thread_id}/messages/", {"client_id": "ws-1", "body": "Hello"}, format="json").status_code

    async def flow():
        anonymous = WebsocketCommunicator(application, "/ws/events/")
        connected, code = await anonymous.connect()
        assert not connected and code == 4401
        token_in_query = WebsocketCommunicator(application, f"/ws/events/?token={token}")
        connected, _ = await token_in_query.connect()
        assert not connected  # tokens are accepted only in the Authorization header

        comm = WebsocketCommunicator(application, "/ws/events/", headers=[(b"authorization", f"Bearer {token}".encode())])
        connected, _ = await comm.connect()
        assert connected
        assert (await comm.receive_json_from())["kind"] == "hello"
        await comm.send_json_to({"type": "ping"})
        assert (await comm.receive_json_from())["kind"] == "pong"
        assert await sync_to_async(send_message)() == 201
        kinds = set()
        for _ in range(3):
            kinds.add((await comm.receive_json_from(timeout=3))["kind"])
            if {"notification", "message.new"} <= kinds:
                break
        assert {"notification", "message.new"} <= kinds
        await comm.disconnect()

    async_to_sync(flow)()
