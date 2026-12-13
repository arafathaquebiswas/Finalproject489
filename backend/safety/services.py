# ========================================================================
# SAFETY: BUSINESS RULES START
# ========================================================================
"""Inspections and the hazard workflow.

Inspections are recorded offline on the phone and submitted with a client-generated
UUID, so reconnecting and resubmitting any number of times stores one inspection.
A failed critical checklist item opens a critical hazard linked to that item.

Hazard status moves Reported -> Assigned -> Resolved -> Verified. A resolved hazard
is either verified by someone other than the person who resolved it, or returned to
Assigned with a reason. Each step is recorded with its time, actor and evidence.
"""

import datetime as dt
import uuid

from django.db import IntegrityError, transaction
from django.utils import timezone
from rest_framework.exceptions import NotFound, PermissionDenied

from core.access import Cap, has_cap, require, staff_user_ids
from core.api import Conflict, as_date, as_datetime, as_int, company_today, fail, get_or_404, iso, user_brief
from core.audit import audit
from core.files import attach, file_brief
from core.models import Business, StoredFile, User, next_number
from core.realtime import send_to_users
from notify.models import Category
from notify.service import publish

from .access import hazard_qs
from .models import ChecklistVersion, Equipment, Hazard, HazardEvent, Inspection, InspectionItem

HS = Hazard.Status
SEVERITIES = Hazard.Severity.values


def _uuid(value, name):
    try:
        return uuid.UUID(str(value))
    except (TypeError, ValueError, AttributeError):
        fail("A unique id generated on the phone is required.", name)


def managers(business_id: int) -> list[int]:
    """People who assign and verify hazard work in a business."""
    return sorted(set(staff_user_ids(business_id, Cap.SAFETY_ASSIGN)) | set(staff_user_ids(business_id, Cap.SAFETY_VERIFY)))


def _photos(user, file_ids, ref_type, ref_id, business, purpose) -> list[str]:
    if file_ids in (None, ""):
        return []
    if not isinstance(file_ids, list):
        fail("Photos must be a list of uploaded file ids.", "photos")
    out = []
    for fid in file_ids[:10]:
        f = attach(fid, user, ref_type, ref_id, business=business, purposes=[purpose])
        out.append(str(f.id))
    return out


# ---------------------------------------------------------------- equipment


# ---------- QR code lookup start ----------
def find_equipment(user, code: str) -> Equipment:
    """Look up equipment from a scanned QR label or a typed code."""
    code = (code or "").strip()
    if not code:
        fail("Scan the QR label or type the equipment code.", "code")
    business_code = None
    if code.upper().startswith("SAFESTITCH:EQ:"):
        parts = code.split(":")
        if len(parts) != 4:
            fail("This QR code is not a SafeStitch equipment label.", "code")
        business_code, code = parts[2], parts[3]
    elif ":" in code or len(code) > 40:
        # Equipment codes have no colons and fit in 40 characters, so this is another kind of
        # QR code or barcode, such as a website link.
        fail("This is not a SafeStitch equipment label or code.", "code")
    from core.access import business_ids

    qs = Equipment.objects.filter(business_id__in=business_ids(user, Cap.SAFETY_INSPECT), code__iexact=code, is_active=True)
    if business_code:
        qs = qs.filter(business__code__iexact=business_code)
    matches = list(qs.select_related("business")[:2])
    if not matches:
        raise NotFound("No equipment with this code in your businesses.")
    if len(matches) > 1:
        fail("This code exists in more than one business. Scan the QR label instead.", "code")
    return matches[0]


def equipment_payload(e: Equipment, with_last=True) -> dict:
    out = {
        "id": e.id,
        "business": e.business_id,
        "code": e.code,
        "name": e.name,
        "category": e.category,
        "location": e.location,
        "is_active": e.is_active,
        "qr_payload": e.qr_payload,
        "checklist": checklist_payload(current_checklist(e.category)),
    }
    if with_last:
        last = e.inspections.order_by("-performed_at").first()
        out["last_inspection"] = (
            {"id": last.id, "performed_at": iso(last.performed_at), "result": last.result, "critical_failures": last.critical_failures}
            if last
            else None
        )
        out["open_hazards"] = e.hazards.filter(status__in=Hazard.OPEN).count()
    return out


def current_checklist(category) -> ChecklistVersion:
    return ChecklistVersion.objects.get(category=category, is_current=True)


def checklist_payload(c: ChecklistVersion) -> dict:
    return {"id": c.id, "category": c.category, "version": c.version, "title": c.title, "items": c.items}


# ---------------------------------------------------------------- inspections


# ---------- Inspection submit start ----------
def submit_inspection(user, data) -> tuple[Inspection, bool]:
    client_uuid = _uuid(data.get("client_uuid"), "client_uuid")
    existing = Inspection.objects.filter(client_uuid=client_uuid).first()
    if existing:
        if existing.inspector_id != user.id:
            raise Conflict("This inspection id was already used by someone else.")
        return existing, False
    equipment = get_or_404(Equipment.objects.select_related("business"), pk=as_int(data.get("equipment"), "equipment"))
    require(user, equipment.business_id, Cap.SAFETY_INSPECT)
    checklist = get_or_404(ChecklistVersion.objects, pk=as_int(data.get("checklist"), "checklist"))
    if checklist.category != equipment.category:
        fail("This checklist is for a different kind of equipment.", "checklist")
    performed_at = as_datetime(data.get("performed_at"), "performed_at")
    if performed_at > timezone.now() + dt.timedelta(minutes=10):
        fail("The inspection time is in the future. Check the phone's clock.", "performed_at")
    raw = data.get("items")
    if not isinstance(raw, list):
        fail("Answer every checklist item.", "items")
    answers = {}
    for item in raw:
        if not isinstance(item, dict) or "key" not in item:
            fail("Each answer needs the checklist item key and a result.", "items")
        answers[str(item["key"])] = item
    expected = {i["key"]: i for i in checklist.items}
    missing = [i["text"] for k, i in expected.items() if k not in answers]
    if missing:
        fail(f"Answer every checklist item. Missing: {'; '.join(missing)}.", "items")
    extra = set(answers) - set(expected)
    if extra:
        fail("Some answers are not on this checklist version.", "items")
    for k, a in answers.items():
        if a.get("result") not in InspectionItem.Result.values:
            fail(f"'{expected[k]['text']}': choose Pass, Fail or N/A.", "items")
        if a["result"] == "FAIL" and not str(a.get("note") or "").strip() and not a.get("photo"):
            fail(f"'{expected[k]['text']}' failed: add a note or a photo describing the problem.", "items")
    try:
        with transaction.atomic():
            critical_failures = sum(1 for k, a in answers.items() if a["result"] == "FAIL" and expected[k]["critical"])
            any_fail = any(a["result"] == "FAIL" for a in answers.values())
            inspection = Inspection.objects.create(
                business=equipment.business,
                equipment=equipment,
                checklist=checklist,
                inspector=user,
                client_uuid=client_uuid,
                performed_at=performed_at,
                result=Inspection.Result.FAIL if any_fail else Inspection.Result.PASS,
                critical_failures=critical_failures,
                notes=str(data.get("notes") or "")[:4000],
            )
            for spec in checklist.items:
                a = answers[spec["key"]]
                photo = None
                if a.get("photo"):
                    photo = attach(
                        a["photo"], user, "inspection", inspection.id, business=equipment.business, purposes=[StoredFile.Purpose.INSPECTION]
                    )
                item = InspectionItem.objects.create(
                    inspection=inspection,
                    key=spec["key"],
                    text=spec["text"],
                    critical=spec["critical"],
                    result=a["result"],
                    note=str(a.get("note") or "")[:2000],
                    photo=photo,
                )
                if item.critical and item.result == "FAIL":
                    _hazard_from_item(user, inspection, item)
            _photos(user, data.get("photos"), "inspection", inspection.id, equipment.business, StoredFile.Purpose.INSPECTION)
    except IntegrityError:
        existing = Inspection.objects.filter(client_uuid=client_uuid).first()
        if existing is None:
            raise
        if existing.inspector_id != user.id:
            raise Conflict("This inspection id was already used by someone else.")
        return existing, False
    return inspection, True


def _hazard_from_item(user, inspection: Inspection, item: InspectionItem) -> Hazard:
    e = inspection.equipment
    hazard = Hazard.objects.create(
        business=inspection.business,
        number=next_number(inspection.business, "hazard", "HZ"),
        title=f"{e.name}: {item.text}"[:200],
        description=item.note or "Critical checklist item failed during inspection.",
        location=e.location,
        severity=Hazard.Severity.CRITICAL,
        reported_by=user,
        equipment=e,
        inspection=inspection,
        inspection_item=item,
    )
    evidence = [str(item.photo_id)] if item.photo_id else []
    HazardEvent.objects.create(
        hazard=hazard, actor=user, kind=HazardEvent.Kind.REPORTED, to_status=HS.REPORTED, note="Raised by a failed critical inspection item.", evidence=evidence
    )
    _notify_critical(hazard, user)
    return hazard


def inspection_payload(i: Inspection, detail=False) -> dict:
    out = {
        "id": i.id,
        "client_uuid": str(i.client_uuid),
        "business": i.business_id,
        "equipment": {"id": i.equipment_id, "code": i.equipment.code, "name": i.equipment.name, "location": i.equipment.location},
        "checklist": {"id": i.checklist_id, "category": i.checklist.category, "version": i.checklist.version},
        "inspector": user_brief(i.inspector),
        "performed_at": iso(i.performed_at),
        "received_at": iso(i.received_at),
        "result": i.result,
        "critical_failures": i.critical_failures,
    }
    if detail:
        out["notes"] = i.notes
        out["items"] = [
            {"key": it.key, "text": it.text, "critical": it.critical, "result": it.result, "note": it.note, "photo": file_brief(it.photo)}
            for it in i.items.select_related("photo")
        ]
        out["photos"] = [file_brief(f) for f in StoredFile.objects.filter(ref_type="inspection", ref_id=str(i.id))]
        out["hazards"] = [{"id": h.id, "number": h.number, "status": h.status, "severity": h.severity} for h in i.hazards.all()]
    return out


# ---------------------------------------------------------------- hazards


def _notify_critical(hazard: Hazard, actor) -> None:
    if hazard.severity not in (Hazard.Severity.CRITICAL, Hazard.Severity.HIGH):
        return
    publish(
        key=f"hazard:{hazard.id}:reported",
        company=hazard.business.company,
        business=hazard.business,
        category=Category.HAZARDS,
        title=f"{hazard.get_severity_display()} hazard: {hazard.title}"[:200],
        body=f"{hazard.location} — reported by {actor.label}",
        target_type="hazard",
        target_id=hazard.id,
        recipients=managers(hazard.business_id),
        exclude=actor.id,
        data={"severity": hazard.severity},
    )


# ---------- Hazard report start ----------
def report(user, data) -> tuple[Hazard, bool]:
    client_uuid = data.get("client_uuid")
    if client_uuid not in (None, ""):
        client_uuid = _uuid(client_uuid, "client_uuid")
        existing = Hazard.objects.filter(client_uuid=client_uuid).first()
        if existing:
            if existing.reported_by_id != user.id:
                raise Conflict("This hazard id was already used by someone else.")
            return existing, False
    else:
        client_uuid = None
    business_id = as_int(data.get("business"), "business")
    require(user, business_id, Cap.SAFETY_REPORT)
    business = Business.objects.select_related("company").get(pk=business_id)
    title = str(data.get("title") or "").strip()
    location = str(data.get("location") or "").strip()
    if not title:
        fail("Describe the hazard in a few words.", "title")
    if not location:
        fail("Say where the hazard is.", "location")
    severity = str(data.get("severity") or "").upper()
    if severity not in SEVERITIES:
        fail("Choose a severity: low, medium, high or critical.", "severity")
    equipment = None
    if data.get("equipment") not in (None, ""):
        equipment = Equipment.objects.filter(pk=as_int(data.get("equipment"), "equipment"), business=business).first()
        if equipment is None:
            fail("This equipment is not in this business.", "equipment")
    try:
        with transaction.atomic():
            hazard = Hazard.objects.create(
                business=business,
                number=next_number(business, "hazard", "HZ"),
                title=title[:200],
                description=str(data.get("description") or "")[:4000],
                location=location[:200],
                severity=severity,
                client_uuid=client_uuid,
                reported_by=user,
                equipment=equipment,
            )
            evidence = _photos(user, data.get("photos"), "hazard", hazard.id, business, StoredFile.Purpose.HAZARD)
            HazardEvent.objects.create(hazard=hazard, actor=user, kind=HazardEvent.Kind.REPORTED, to_status=HS.REPORTED, evidence=evidence)
            _notify_critical(hazard, user)
            _broadcast(hazard)
    except IntegrityError:
        if client_uuid is None:
            raise
        return Hazard.objects.get(client_uuid=client_uuid), False
    return hazard, True


def _broadcast(hazard: Hazard) -> None:
    ids = set(staff_user_ids(hazard.business_id, Cap.SAFETY_VIEW))
    ids.update(u for u in (hazard.reported_by_id, hazard.owner_id) if u)
    send_to_users(ids, "hazard.updated", {"id": hazard.id, "status": hazard.status, "business": hazard.business_id})


def _locked(user, hazard_id, expected: str) -> Hazard:
    if not hazard_qs(user).filter(pk=hazard_id).exists():
        raise NotFound()
    hazard = Hazard.objects.select_for_update(of=("self",)).select_related("business__company").get(pk=hazard_id)
    if hazard.status != expected:
        raise Conflict(f"This hazard is now {hazard.get_status_display().lower()}. Refresh to see the latest.")
    return hazard


def _event(hazard, actor, kind, from_status, note="", evidence=None):
    HazardEvent.objects.create(
        hazard=hazard, actor=actor, kind=kind, from_status=from_status, to_status=hazard.status, note=note, evidence=evidence or []
    )


# ---------- Hazard assign start ----------
def assign(user, hazard_id, data) -> Hazard:
    with transaction.atomic():
        hazard = Hazard.objects.select_for_update().filter(pk=hazard_id).first()
        if hazard is None or not hazard_qs(user).filter(pk=hazard_id).exists():
            raise NotFound()
        require(user, hazard.business_id, Cap.SAFETY_ASSIGN, "Only a holder or manager can assign hazard work.")
        if hazard.status not in (HS.REPORTED, HS.ASSIGNED):
            raise Conflict(f"This hazard is already {hazard.get_status_display().lower()}.")
        owner = User.objects.filter(pk=as_int(data.get("owner"), "owner"), company_id=user.company_id, is_active=True).first()
        if owner is None or owner.is_customer or not has_cap(owner, hazard.business_id, Cap.VIEW):
            fail("Choose a member of staff of this business.", "owner")
        due = as_date(data.get("due_date"), "due_date", required=True)
        if due < company_today(hazard.business.company):
            fail("The due date is in the past.", "due_date")
        before = hazard.status
        hazard.owner, hazard.due_date = owner, due
        hazard.assigned_by, hazard.assigned_at = user, timezone.now()
        hazard.status = HS.ASSIGNED
        hazard.overdue_notified_for = None
        hazard.save()
        _event(hazard, user, HazardEvent.Kind.ASSIGNED, before, f"Assigned to {owner.label}, due {due.isoformat()}. {data.get('note') or ''}".strip())
        publish(
            key=f"hazard:{hazard.id}:assigned:{hazard.events.count()}",
            company=hazard.business.company,
            business=hazard.business,
            category=Category.HAZARDS,
            title=f"Hazard assigned to you: {hazard.title}"[:200],
            body=f"{hazard.get_severity_display()} — due {due.strftime('%d %b %Y')} — {hazard.location}",
            target_type="hazard",
            target_id=hazard.id,
            recipients=[owner.id],
            exclude=user.id,
        )
        _broadcast(hazard)
    return hazard


# ---------- Hazard resolve start ----------
def resolve(user, hazard_id, data) -> Hazard:
    with transaction.atomic():
        hazard = _locked(user, hazard_id, HS.ASSIGNED)
        if user.id != hazard.owner_id and not has_cap(user, hazard.business_id, Cap.SAFETY_ASSIGN):
            raise PermissionDenied("Only the person this hazard is assigned to can resolve it.")
        note = str(data.get("note") or "").strip()
        if not note:
            fail("Describe what was done to fix the hazard.", "note")
        evidence = _photos(user, data.get("photos"), "hazard", hazard.id, hazard.business, StoredFile.Purpose.HAZARD)
        if hazard.severity in (Hazard.Severity.CRITICAL, Hazard.Severity.HIGH) and not evidence:
            fail("Add at least one photo showing the fix.", "photos")
        hazard.status = HS.RESOLVED
        hazard.resolved_by, hazard.resolved_at, hazard.resolution_note = user, timezone.now(), note
        hazard.save()
        _event(hazard, user, HazardEvent.Kind.RESOLVED, HS.ASSIGNED, note, evidence)
        reviewers = [u for u in staff_user_ids(hazard.business_id, Cap.SAFETY_VERIFY) if u != user.id]
        publish(
            key=f"hazard:{hazard.id}:resolved:{hazard.events.count()}",
            company=hazard.business.company,
            business=hazard.business,
            category=Category.HAZARDS,
            title=f"Fix ready to verify: {hazard.title}"[:200],
            body=f"Resolved by {user.label}: {note[:120]}",
            target_type="hazard",
            target_id=hazard.id,
            recipients=reviewers,
        )
        _broadcast(hazard)
    return hazard


# ---------- Hazard verify start ----------
def review(user, hazard_id, data, approve: bool) -> Hazard:
    with transaction.atomic():
        hazard = _locked(user, hazard_id, HS.RESOLVED)
        require(user, hazard.business_id, Cap.SAFETY_VERIFY, "You are not permitted to verify safety fixes.")
        if user.id == hazard.resolved_by_id:
            raise PermissionDenied("Someone other than the person who resolved this hazard must verify it.")
        note = str(data.get("note") or "").strip()
        evidence = _photos(user, data.get("photos"), "hazard", hazard.id, hazard.business, StoredFile.Purpose.HAZARD)
        if approve:
            hazard.status = HS.VERIFIED
            hazard.verified_by, hazard.verified_at, hazard.verification_note = user, timezone.now(), note
            kind, title = HazardEvent.Kind.VERIFIED, f"Hazard closed: {hazard.title}"
        else:
            if not note:
                fail("Say why the fix is not accepted.", "note")
            hazard.status = HS.ASSIGNED
            hazard.times_returned += 1
            hazard.resolved_by, hazard.resolved_at, hazard.resolution_note = None, None, ""
            kind, title = HazardEvent.Kind.RETURNED, f"Fix returned: {hazard.title}"
        hazard.save()
        _event(hazard, user, kind, HS.RESOLVED, note, evidence)
        audit(user, f"hazard.{kind.lower()}", hazard, business=hazard.business, note=note)
        publish(
            key=f"hazard:{hazard.id}:{kind.lower()}:{hazard.events.count()}",
            company=hazard.business.company,
            business=hazard.business,
            category=Category.HAZARDS,
            title=title[:200],
            body=note[:200] or f"Verified by {user.label}",
            target_type="hazard",
            target_id=hazard.id,
            recipients=[u for u in {hazard.owner_id, hazard.reported_by_id} if u],
            exclude=user.id,
        )
        _broadcast(hazard)
    return hazard


def attention(business_ids, today) -> dict:
    """Overdue and critical open hazards for the managers' screen and dashboard."""
    open_qs = Hazard.objects.filter(business_id__in=business_ids, status__in=Hazard.OPEN).select_related("owner", "business")
    overdue = open_qs.filter(due_date__lt=today).exclude(status=HS.RESOLVED)
    critical = open_qs.filter(severity=Hazard.Severity.CRITICAL)
    return {
        "overdue": [hazard_payload(h, today) for h in overdue.order_by("due_date")[:100]],
        "critical_open": [hazard_payload(h, today) for h in critical.order_by("reported_at")[:100]],
        "counts": {
            "open": open_qs.count(),
            "overdue": overdue.count(),
            "critical_open": critical.count(),
            "awaiting_verification": open_qs.filter(status=HS.RESOLVED).count(),
            "unassigned": open_qs.filter(status=HS.REPORTED).count(),
        },
    }


def notify_overdue(now=None) -> int:
    """Scheduler job: tell the owner and managers once when a hazard passes its due date."""
    now = now or timezone.now()
    count = 0
    qs = Hazard.objects.filter(status=HS.ASSIGNED, due_date__isnull=False).select_related("business__company", "owner")
    for h in qs:
        today = company_today(h.business.company)
        if h.due_date >= today or h.overdue_notified_for == h.due_date:
            continue
        publish(
            key=f"hazard:{h.id}:overdue:{h.due_date.isoformat()}",
            company=h.business.company,
            business=h.business,
            category=Category.HAZARDS,
            title=f"Overdue hazard: {h.title}"[:200],
            body=f"Was due {h.due_date.strftime('%d %b %Y')} — owner {h.owner.label if h.owner else 'unassigned'}",
            target_type="hazard",
            target_id=h.id,
            recipients=managers(h.business_id) + ([h.owner_id] if h.owner_id else []),
        )
        Hazard.objects.filter(pk=h.pk).update(overdue_notified_for=h.due_date)
        count += 1
    return count


def hazard_payload(h: Hazard, today=None, detail=False) -> dict:
    today = today or company_today(h.business.company)
    out = {
        "id": h.id,
        "number": h.number,
        "business": h.business_id,
        "title": h.title,
        "location": h.location,
        "severity": h.severity,
        "status": h.status,
        "reported_by": user_brief(h.reported_by),
        "reported_at": iso(h.reported_at),
        "owner": user_brief(h.owner),
        "due_date": iso(h.due_date),
        "overdue": bool(h.due_date and h.due_date < today and h.status == HS.ASSIGNED),
        "equipment": {"id": h.equipment_id, "code": h.equipment.code, "name": h.equipment.name} if h.equipment_id else None,
        "inspection": h.inspection_id,
        "times_returned": h.times_returned,
    }
    if detail:
        files = {str(f.id): f for f in StoredFile.objects.filter(ref_type="hazard", ref_id=str(h.id))}
        if h.inspection_item_id and h.inspection_item.photo_id:
            files[str(h.inspection_item.photo_id)] = h.inspection_item.photo
        out.update(
            {
                "description": h.description,
                "assigned_by": user_brief(h.assigned_by),
                "assigned_at": iso(h.assigned_at),
                "resolved_by": user_brief(h.resolved_by),
                "resolved_at": iso(h.resolved_at),
                "resolution_note": h.resolution_note,
                "verified_by": user_brief(h.verified_by),
                "verified_at": iso(h.verified_at),
                "verification_note": h.verification_note,
                "history": [
                    {
                        "kind": e.kind,
                        "actor": user_brief(e.actor),
                        "from": e.from_status or None,
                        "to": e.to_status,
                        "note": e.note,
                        "at": iso(e.created_at),
                        "evidence": [file_brief(files[f]) for f in e.evidence if f in files],
                    }
                    for e in h.events.select_related("actor")
                ],
            }
        )
    return out

# ========================================================================
# SAFETY: BUSINESS RULES END
# ========================================================================
