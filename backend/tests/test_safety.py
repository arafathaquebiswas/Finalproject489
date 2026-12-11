"""Acceptance: an offline inspection reconnected twice is stored once; a critical
hazard is resolved with evidence and verified by a separate account."""

import datetime as dt
import threading
import uuid

import pytest
from django.core.files.uploadedfile import SimpleUploadedFile
from django.db import connection
from django.utils import timezone

from notify.models import Category, Notification
from safety.models import ChecklistVersion, Hazard, Inspection
from core.api import company_today
from safety.services import notify_overdue

from .helpers import api, build_world

PNG = b"\x89PNG\r\n\x1a\n" + b"\x01" * 64


def photo(client, business, purpose, ref):
    r = client.post("/api/v1/files/", {"purpose": purpose, "business": business.id, "client_ref": ref, "file": SimpleUploadedFile(f"{ref}.png", PNG)}, format="multipart")
    assert r.status_code == 201, r.content
    return r.json()["id"]


def inspection_body(w, client_uuid, photo_id, fail_pressure=True):
    checklist = ChecklistVersion.objects.get(category="FIRE", is_current=True)
    items = []
    for spec in checklist.items:
        result = "PASS"
        item = {"key": spec["key"], "result": result}
        if spec["key"] == "pressure" and fail_pressure:
            item.update(result="FAIL", note="Gauge in the red zone", photo=photo_id)
        if spec["key"] == "hose":
            item["result"] = "NA"
        items.append(item)
    return {
        "client_uuid": client_uuid,
        "equipment": w.extinguisher_a.id,
        "checklist": checklist.id,
        "performed_at": (timezone.now() - dt.timedelta(hours=2)).isoformat(),
        "items": items,
        "notes": "Recorded offline on the sewing floor",
    }


def test_qr_lookup_is_scoped_to_the_inspectors_business(world):
    w = world
    r = api(w.ops_a).get("/api/v1/equipment/lookup/", {"code": "SAFESTITCH:EQ:ALP:FE-001"})
    assert r.status_code == 200, r.content
    assert r.json()["id"] == w.extinguisher_a.id and r.json()["checklist"]["category"] == "FIRE"
    assert api(w.ops_a).get("/api/v1/equipment/lookup/", {"code": "fe-001"}).json()["id"] == w.extinguisher_a.id
    assert api(w.ops_b).get("/api/v1/equipment/lookup/", {"code": "SAFESTITCH:EQ:ALP:FE-001"}).status_code == 404
    assert api(w.cust_both).get("/api/v1/equipment/lookup/", {"code": "FE-001"}).status_code == 403


def test_a_scanned_website_link_or_other_label_is_named_as_not_ours(world):
    w = world
    for scanned in ["https://example.com/menu", "WIFI:S:Factory;T:WPA;;", "X" * 41]:
        r = api(w.ops_a).get("/api/v1/equipment/lookup/", {"code": scanned})
        assert r.status_code == 400, scanned
        assert "not a SafeStitch equipment label or code" in r.content.decode()
    # A malformed SafeStitch label keeps its own message, and an unknown plain code is still "not found".
    assert "not a SafeStitch equipment label." in api(w.ops_a).get("/api/v1/equipment/lookup/", {"code": "SAFESTITCH:EQ:FE-001"}).content.decode()
    assert api(w.ops_a).get("/api/v1/equipment/lookup/", {"code": "FE-999"}).status_code == 404


def test_offline_inspection_reconnected_twice_is_one_submission(world):
    w = world
    ops = api(w.ops_a)
    pid = photo(ops, w.a, "INSPECTION", "offline-photo-1")
    assert photo(ops, w.a, "INSPECTION", "offline-photo-1") == pid  # photo upload retried: same file
    body = inspection_body(w, str(uuid.uuid4()), pid)
    responses = [ops.post("/api/v1/inspections/", body, format="json") for _ in range(3)]
    assert [r.status_code for r in responses] == [201, 200, 200]
    assert len({r.json()["id"] for r in responses}) == 1
    assert Inspection.objects.count() == 1
    i = responses[0].json()
    assert i["result"] == "FAIL" and i["critical_failures"] == 1
    assert i["checklist"]["version"] == 1 and i["inspector"]["username"] == "ops_a"
    assert [it["result"] for it in i["items"] if it["key"] == "hose"] == ["NA"]
    # The failed critical item opened one critical hazard, traceable to the item.
    assert Hazard.objects.count() == 1
    h = Hazard.objects.get()
    assert h.severity == "CRITICAL" and h.inspection_item.key == "pressure"
    assert i["hazards"][0]["id"] == h.id
    managers = Notification.objects.filter(category=Category.HAZARDS, target_id=str(h.id))
    assert set(managers.values_list("recipient__username", flat=True)) == {"boss", "holder_a", "verifier_a"}


@pytest.mark.django_db(transaction=True)
def test_parallel_resubmission_is_still_one():
    if connection.vendor != "postgresql":
        pytest.skip("needs PostgreSQL")
    w = build_world()
    ops = [api(w.ops_a), api(w.ops_a)]
    pid = photo(ops[0], w.a, "INSPECTION", "p-par")
    body = inspection_body(w, str(uuid.uuid4()), pid)
    barrier, codes = threading.Barrier(2), []

    def submit(c):
        barrier.wait()
        try:
            codes.append(c.post("/api/v1/inspections/", body, format="json").status_code)
        finally:
            connection.close()

    threads = [threading.Thread(target=submit, args=(c,)) for c in ops]
    [t.start() for t in threads]
    [t.join() for t in threads]
    assert sorted(codes) == [200, 201]
    assert Inspection.objects.count() == 1 and Hazard.objects.count() == 1


def test_checklist_must_be_complete_and_failures_described(world):
    w = world
    ops = api(w.ops_a)
    body = inspection_body(w, str(uuid.uuid4()), None, fail_pressure=False)
    short = dict(body, items=body["items"][:-1])
    assert ops.post("/api/v1/inspections/", short, format="json").status_code == 400
    undescribed = dict(body, client_uuid=str(uuid.uuid4()), items=[dict(i, result="FAIL") if i["key"] == "seal" else i for i in body["items"]])
    assert ops.post("/api/v1/inspections/", undescribed, format="json").status_code == 400
    # Sellers report hazards but do not inspect.
    assert api(w.seller_a1).post("/api/v1/inspections/", dict(body, client_uuid=str(uuid.uuid4())), format="json").status_code == 403
    ok = ops.post("/api/v1/inspections/", body, format="json")
    assert ok.status_code == 201 and ok.json()["result"] == "PASS"


def test_critical_hazard_resolved_with_evidence_and_verified_by_someone_else(world):
    w = world
    reporter = api(w.seller_a1)
    r = reporter.post("/api/v1/hazards/", {
        "business": w.a.id, "title": "Exposed wiring at sewing line 3", "location": "Line 3", "severity": "CRITICAL",
        "client_uuid": str(uuid.uuid4()), "photos": [photo(reporter, w.a, "HAZARD", "hz-1")],
    }, format="json")
    assert r.status_code == 201, r.content
    hid = r.json()["id"]
    assert r.json()["status"] == "REPORTED"

    # Only management assigns.
    assert api(w.ops_a).post(f"/api/v1/hazards/{hid}/assign/", {"owner": w.verifier_a.id, "due_date": "2099-01-01"}, format="json").status_code == 403
    r = api(w.holder_a).post(f"/api/v1/hazards/{hid}/assign/", {"owner": w.verifier_a.id, "due_date": (company_today(w.company) + dt.timedelta(days=2)).isoformat()}, format="json")
    assert r.status_code == 200 and r.json()["status"] == "ASSIGNED"
    assert Notification.objects.filter(recipient=w.verifier_a, title__startswith="Hazard assigned").count() == 1

    owner = api(w.verifier_a)
    assert owner.post(f"/api/v1/hazards/{hid}/resolve/", {"note": "Re-terminated cable"}, format="json").status_code == 400  # evidence needed
    r = owner.post(f"/api/v1/hazards/{hid}/resolve/", {"note": "Re-terminated cable and fitted cover", "photos": [photo(owner, w.a, "HAZARD", "fix-1")]}, format="json")
    assert r.status_code == 200 and r.json()["status"] == "RESOLVED"

    # The resolver may verify fixes in general, but never their own.
    r = owner.post(f"/api/v1/hazards/{hid}/verify/", {"note": "ok"}, format="json")
    assert r.status_code == 403 and "other than" in r.json()["detail"]
    assert api(w.ops_a).post(f"/api/v1/hazards/{hid}/verify/", {}, format="json").status_code == 403  # no verify permission
    r = api(w.holder_a).post(f"/api/v1/hazards/{hid}/verify/", {"note": "Checked on site"}, format="json")
    assert r.status_code == 200, r.content
    h = r.json()
    assert h["status"] == "VERIFIED"
    assert h["verified_by"]["username"] == "holder_a" and h["resolved_by"]["username"] == "verifier_a"
    assert [e["kind"] for e in h["history"]] == ["REPORTED", "ASSIGNED", "RESOLVED", "VERIFIED"]
    assert all(e["at"] for e in h["history"])
    assert len(h["history"][2]["evidence"]) == 1 and len(h["history"][0]["evidence"]) == 1
    # Acting on it again is refused, not repeated.
    assert api(w.holder_a).post(f"/api/v1/hazards/{hid}/verify/", {}, format="json").status_code == 409


def test_returned_fix_goes_back_to_the_owner(world):
    w = world
    hid = api(w.ops_a).post("/api/v1/hazards/", {"business": w.a.id, "title": "Blocked exit", "location": "Store", "severity": "MEDIUM"}, format="json").json()["id"]
    api(w.holder_a).post(f"/api/v1/hazards/{hid}/assign/", {"owner": w.ops_a.id, "due_date": company_today(w.company).isoformat()}, format="json")
    assert api(w.ops_a).post(f"/api/v1/hazards/{hid}/resolve/", {"note": "Moved boxes"}, format="json").status_code == 200
    assert api(w.verifier_a).post(f"/api/v1/hazards/{hid}/return/", {}, format="json").status_code == 400  # reason needed
    r = api(w.verifier_a).post(f"/api/v1/hazards/{hid}/return/", {"note": "Boxes are back in the aisle"}, format="json")
    assert r.json()["status"] == "ASSIGNED" and r.json()["times_returned"] == 1
    assert Notification.objects.filter(recipient=w.ops_a, title__startswith="Fix returned").count() == 1


def test_managers_see_overdue_and_critical_open_hazards(world):
    w = world
    h1 = api(w.ops_a).post("/api/v1/hazards/", {"business": w.a.id, "title": "Loose socket", "location": "Office", "severity": "HIGH"}, format="json").json()["id"]
    h2 = api(w.ops_a).post("/api/v1/hazards/", {"business": w.a.id, "title": "Gas smell", "location": "Kitchen", "severity": "CRITICAL"}, format="json").json()["id"]
    api(w.holder_a).post(f"/api/v1/hazards/{h1}/assign/", {"owner": w.ops_a.id, "due_date": company_today(w.company).isoformat()}, format="json")
    Hazard.objects.filter(pk=h1).update(due_date=company_today(w.company) - dt.timedelta(days=3))
    a = api(w.holder_a).get("/api/v1/hazards/attention/").json()
    assert [h["id"] for h in a["overdue"]] == [h1]
    assert [h["id"] for h in a["critical_open"]] == [h2]
    assert a["counts"]["unassigned"] == 1
    assert notify_overdue() == 1 and notify_overdue() == 0
    assert Notification.objects.filter(recipient=w.ops_a, title__startswith="Overdue").count() == 1
    # Other business and customers see nothing.
    assert api(w.holder_b).get("/api/v1/hazards/attention/").json()["counts"]["open"] == 0
    assert api(w.ops_b).get(f"/api/v1/hazards/{h1}/").status_code == 404
    # The dashboard shows the same counts.
    d = api(w.holder_a).get(f"/api/v1/dashboard/summary/?business={w.a.id}").json()
    assert d["safety"]["overdue"] == 1 and d["safety"]["critical_open"] == 1
