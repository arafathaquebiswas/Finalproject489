# ========================================================================
# PRODUCTION & DISPATCH: BUSINESS RULES START
# ========================================================================
"""Production jobs, stage counts, dispatches and returns.

Rules:
- A confirmed order becomes one job with a line per style, colour and size.
- Each stage can record at most what the previous stage produced (cutting at most the
  ordered quantity).
- Packing adds finished pieces to stock; a dispatch takes them out; a return puts them back.
- Pieces available to dispatch = packed - (dispatched - returned).
- A dispatch sent twice with the same client reference is recorded once.
"""

from collections import defaultdict

from django.db import IntegrityError, transaction
from django.db.models import Sum
from rest_framework.exceptions import PermissionDenied

from core.access import Cap, has_cap, staff_user_ids
from core.api import as_date, as_int, company_today, fail, iso, user_brief
from core.audit import audit
from core.models import next_number
from core.realtime import send_to_users
from notify.models import Category
from notify.service import publish
from supply.models import Item, Location, StockMovement, Unit

from .models import STAGES, Job, JobLine, SalesReturn, SalesReturnLine, Shipment, ShipmentLine, StageEntry


def create_job_for_order(order) -> Job:
    existing = Job.objects.filter(order=order).first()
    if existing:
        return existing
    job = Job.objects.create(business=order.business, order=order, number=next_number(order.business, "job", "JOB"))
    for line in order.lines.all():
        JobLine.objects.create(job=job, order_line=line, quantity=line.quantity)
    publish(
        key=f"job:{job.id}:created",
        company=order.business.company,
        business=order.business,
        category=Category.ORDERS,
        title=f"New production job {job.number}",
        body=f"Order {order.number} for {order.buyer.name} is confirmed and ready for production.",
        target_type="job",
        target_id=job.id,
        recipients=staff_user_ids(order.business_id, Cap.PRODUCTION_MANAGE),
    )
    return job


def stage_totals(job_line_ids) -> dict[int, dict[str, int]]:
    totals: dict[int, dict[str, int]] = defaultdict(lambda: {s: 0 for s in STAGES})
    rows = StageEntry.objects.filter(job_line_id__in=job_line_ids).values("job_line_id", "stage").annotate(q=Sum("quantity"))
    for r in rows:
        totals[r["job_line_id"]][r["stage"]] = r["q"]
    return totals


def shipped_and_returned(order_line_ids) -> tuple[dict[int, int], dict[int, int]]:
    shipped = {
        r["order_line_id"]: r["q"]
        for r in ShipmentLine.objects.filter(order_line_id__in=order_line_ids).values("order_line_id").annotate(q=Sum("quantity"))
    }
    returned = {
        r["order_line_id"]: r["q"]
        for r in SalesReturnLine.objects.filter(order_line_id__in=order_line_ids).values("order_line_id").annotate(q=Sum("quantity"))
    }
    return shipped, returned


def finished_item(business, order_line) -> Item:
    sku = f"FG-{order_line.style_code}-{order_line.colour}-{order_line.size}"[:60]
    item, _ = Item.objects.get_or_create(
        business=business,
        sku=sku,
        defaults={
            "name": f"{order_line.garment_name} {order_line.colour} {order_line.size}".strip(),
            "kind": Item.Kind.FINISHED,
            "unit": Unit.PIECE,
            "garment_id": order_line.garment_id,
            "colour": order_line.colour,
            "size": order_line.size,
        },
    )
    return item


def finished_location(business) -> Location:
    location, _ = Location.objects.get_or_create(business=business, name="Finished goods")
    return location


def _broadcast(job_or_order_business_id, kind, payload):
    send_to_users(staff_user_ids(job_or_order_business_id, Cap.PRODUCTION_VIEW), kind, payload)


def record_stage(user, job: Job, data) -> StageEntry:
    stage = data.get("stage")
    if stage not in STAGES:
        fail("Choose cutting, sewing, finishing or packing.", "stage")
    try:
        quantity = int(str(data.get("quantity")))
    except (TypeError, ValueError):
        fail("Enter a whole number of pieces.", "quantity")
    if quantity < 1:
        fail("Enter at least 1 piece.", "quantity")
    client_ref = str(data.get("client_ref", ""))[:64]
    if client_ref:
        existing = StageEntry.objects.filter(recorded_by=user, client_ref=client_ref).first()
        if existing:
            return existing
    try:
        with transaction.atomic():
            job = Job.objects.select_for_update().get(pk=job.pk)
            if job.status == Job.Status.CANCELLED:
                fail("This job is cancelled.")
            line = JobLine.objects.filter(job=job, pk=as_int(data.get("job_line"), "job_line")).select_related("order_line").first()
            if line is None:
                fail("Choose a line of this job.", "job_line")
            totals = stage_totals([line.id])[line.id]
            index = STAGES.index(stage)
            limit = line.quantity if index == 0 else totals[STAGES[index - 1]]
            remaining = limit - totals[stage]
            if quantity > remaining:
                source = "ordered" if index == 0 else STAGES[index - 1].lower()
                fail(f"Only {max(remaining, 0)} more pieces can be recorded for {stage.lower()} (limited by {source}).", "quantity")
            entry = StageEntry.objects.create(
                job_line=line, stage=stage, quantity=quantity, note=str(data.get("note", "")), recorded_by=user, client_ref=client_ref
            )
            if stage == "PACKING":
                StockMovement.objects.create(
                    business=job.business, location=finished_location(job.business), item=finished_item(job.business, line.order_line),
                    unit=Unit.PIECE, quantity=quantity, kind=StockMovement.Kind.OUTPUT, job=job,
                    source_type="stage", source_id=entry.id, created_by=user,
                )
            all_totals = stage_totals(list(job.lines.values_list("id", flat=True)))
            packed_all = all(all_totals[l.id]["PACKING"] >= l.quantity for l in job.lines.all())
            job.status = Job.Status.COMPLETED if packed_all else Job.Status.IN_PROGRESS
            job.save(update_fields=["status", "updated_at"])
            _broadcast(job.business_id, "job.updated", {"id": job.id, "order": job.order_id})
    except IntegrityError:
        if client_ref:
            return StageEntry.objects.get(recorded_by=user, client_ref=client_ref)
        raise
    return entry


def _requested_lines(order, data):
    raw = data.get("lines")
    if not isinstance(raw, list) or not raw:
        fail("Enter the pieces for at least one line.", "lines")
    lines = {l.id: l for l in order.lines.all()}
    result = {}
    for i, item in enumerate(raw, 1):
        ol = lines.get(as_int(item.get("order_line"), "lines"))
        if ol is None:
            fail(f"Line {i} is not part of this order.", "lines")
        try:
            q = int(str(item.get("quantity")))
        except (TypeError, ValueError):
            fail(f"Line {i}: enter a whole number of pieces.", "lines")
        if q < 0:
            fail(f"Line {i}: the quantity cannot be negative.", "lines")
        if q:
            result[ol.id] = (ol, result.get(ol.id, (ol, 0))[1] + q)
    if not result:
        fail("Enter the pieces for at least one line.", "lines")
    return result


def dispatch(user, order, data) -> tuple[Shipment, bool]:
    from orders.models import Order

    client_ref = str(data.get("client_ref", ""))[:64]
    try:
        with transaction.atomic():
            order = Order.objects.select_for_update(of=("self",)).select_related("business__company", "buyer").get(pk=order.pk)
            if client_ref:
                existing = Shipment.objects.filter(order=order, client_ref=client_ref).first()
                if existing:
                    return existing, False
            if order.status != Order.Status.CONFIRMED:
                fail("Only a confirmed order can be dispatched.")
            requested = _requested_lines(order, data)
            job = Job.objects.get(order=order)
            totals = stage_totals(list(job.lines.values_list("id", flat=True)))
            shipped, returned = shipped_and_returned(list(requested))
            for ol, q in requested.values():
                packed = totals[ol.job_line.id]["PACKING"]
                available = packed - (shipped.get(ol.id, 0) - returned.get(ol.id, 0))
                if q > available:
                    fail(f"{ol.label()}: only {max(available, 0)} packed pieces are ready to dispatch.", "lines")
            shipment = Shipment.objects.create(
                business=order.business, order=order, number=next_number(order.business, "shipment", "SHP"),
                dispatched_on=as_date(data.get("dispatched_on"), "dispatched_on") or company_today(order.business.company),
                dispatched_by=user, carrier=str(data.get("carrier", ""))[:120], tracking=str(data.get("tracking", ""))[:120],
                note=str(data.get("note", "")), client_ref=client_ref,
            )
            location = finished_location(order.business)
            for ol, q in requested.values():
                line = ShipmentLine.objects.create(shipment=shipment, order_line=ol, quantity=q)
                StockMovement.objects.create(
                    business=order.business, location=location, item=finished_item(order.business, ol), unit=Unit.PIECE,
                    quantity=-q, kind=StockMovement.Kind.DISPATCH, job=job, source_type="shipment", source_id=shipment.id,
                    source_line=line.id, created_by=user,
                )
            summary = delivery_summary(order)
            from orders.services import buyer_user_ids

            publish(
                key=f"shipment:{shipment.id}:dispatched",
                company=order.business.company,
                business=order.business,
                category=Category.DELIVERIES,
                title=f"Order {order.number}: {sum(q for _, q in requested.values())} pieces dispatched",
                body=f"{summary['totals']['pending']} pieces are still to come." if summary["totals"]["pending"] else "Your order is fully delivered.",
                target_type="order",
                target_id=order.id,
                recipients=buyer_user_ids(order),
            )
            send_to_users(buyer_user_ids(order) + staff_user_ids(order.business_id, Cap.ORDERS_VIEW), "order.updated", {"id": order.id})
    except IntegrityError:
        if client_ref:
            return Shipment.objects.get(order=order, client_ref=client_ref), False
        raise
    return shipment, True


def record_return(user, order, data) -> tuple[SalesReturn, bool]:
    from orders.models import Order

    reason = str(data.get("reason", "")).strip()
    if not reason:
        fail("Give the reason for the return.", "reason")
    client_ref = str(data.get("client_ref", ""))[:64]
    try:
        with transaction.atomic():
            order = Order.objects.select_for_update(of=("self",)).select_related("business").get(pk=order.pk)
            if client_ref:
                existing = SalesReturn.objects.filter(order=order, client_ref=client_ref).first()
                if existing:
                    return existing, False
            requested = _requested_lines(order, data)
            shipped, returned = shipped_and_returned(list(requested))
            for ol, q in requested.values():
                net = shipped.get(ol.id, 0) - returned.get(ol.id, 0)
                if q > net:
                    fail(f"{ol.label()}: only {net} delivered pieces can be returned.", "lines")
            shipment = None
            if data.get("shipment"):
                shipment = Shipment.objects.filter(order=order, pk=as_int(data["shipment"], "shipment")).first()
            sales_return = SalesReturn.objects.create(
                business=order.business, order=order, shipment=shipment, number=next_number(order.business, "return", "RET"),
                returned_on=as_date(data.get("returned_on"), "returned_on") or company_today(order.business.company),
                reason=reason, recorded_by=user, client_ref=client_ref,
            )
            location = finished_location(order.business)
            job = Job.objects.get(order=order)
            for ol, q in requested.values():
                line = SalesReturnLine.objects.create(sales_return=sales_return, order_line=ol, quantity=q)
                StockMovement.objects.create(
                    business=order.business, location=location, item=finished_item(order.business, ol), unit=Unit.PIECE,
                    quantity=q, kind=StockMovement.Kind.RETURN, job=job, source_type="return", source_id=sales_return.id,
                    source_line=line.id, created_by=user,
                )
            audit(user, "sales.return_recorded", sales_return, business=order.business, order=order.number,
                  pieces=sum(q for _, q in requested.values()), reason=reason)
    except IntegrityError:
        if client_ref:
            return SalesReturn.objects.get(order=order, client_ref=client_ref), False
        raise
    return sales_return, True


def delivery_summary(order, detailed: bool = False) -> dict:
    lines = list(order.lines.all())
    ids = [l.id for l in lines]
    shipped, returned = shipped_and_returned(ids)
    job = Job.objects.filter(order=order).first()
    totals = stage_totals([jl.id for jl in job.lines.all()]) if (job and detailed) else {}
    job_lines = {jl.order_line_id: jl.id for jl in job.lines.all()} if job else {}
    result_lines, sums = [], {"ordered": 0, "dispatched": 0, "returned": 0, "delivered": 0, "pending": 0}
    for l in lines:
        s, r = shipped.get(l.id, 0), returned.get(l.id, 0)
        delivered = s - r
        row = {
            "order_line": l.id,
            "label": l.label(),
            "style_code": l.style_code,
            "colour": l.colour,
            "size": l.size,
            "ordered": l.quantity,
            "dispatched": s,
            "returned": r,
            "delivered": delivered,
            "pending": max(l.quantity - delivered, 0),
        }
        if detailed and l.id in job_lines:
            row["job_line"] = job_lines[l.id]
            row["stages"] = totals[job_lines[l.id]]
            row["ready_to_dispatch"] = totals[job_lines[l.id]]["PACKING"] - delivered
        result_lines.append(row)
        for k in sums:
            sums[k] += row[k]
    data = {
        "lines": result_lines,
        "totals": sums,
        "shipments": [
            {
                "id": sh.id,
                "number": sh.number,
                "dispatched_on": iso(sh.dispatched_on),
                "carrier": sh.carrier,
                "tracking": sh.tracking,
                "pieces": sum(x.quantity for x in sh.lines.all()),
            }
            for sh in order.shipments.prefetch_related("lines")
        ],
        "returns": [
            {"id": rt.id, "number": rt.number, "returned_on": iso(rt.returned_on), "reason": rt.reason,
             "pieces": sum(x.quantity for x in rt.lines.all())}
            for rt in order.returns.prefetch_related("lines")
        ],
    }
    if detailed and job:
        data["job"] = {"id": job.id, "number": job.number, "status": job.status, "assigned_to": user_brief(job.assigned_to)}
    return data


def job_payload(job: Job, detail: bool = False) -> dict:
    order = job.order
    lines = list(job.lines.select_related("order_line"))
    totals = stage_totals([l.id for l in lines])
    ordered = sum(l.quantity for l in lines)
    data = {
        "id": job.id,
        "business": job.business_id,
        "number": job.number,
        "status": job.status,
        "status_label": job.get_status_display(),
        "order": {"id": order.id, "number": order.number, "buyer": order.buyer.name},
        "assigned_to": user_brief(job.assigned_to),
        "ordered": ordered,
        "stages": {s: sum(totals[l.id][s] for l in lines) for s in STAGES},
        "created_at": iso(job.created_at),
    }
    if detail:
        data["lines"] = [
            {"id": l.id, "order_line": l.order_line_id, "label": l.order_line.label(), "quantity": l.quantity, "stages": totals[l.id]}
            for l in lines
        ]
        data["delivery"] = delivery_summary(order, detailed=True)
        data["entries"] = [
            {"id": e.id, "job_line": e.job_line_id, "stage": e.stage, "quantity": e.quantity, "note": e.note,
             "recorded_by": user_brief(e.recorded_by), "recorded_at": iso(e.recorded_at)}
            for e in StageEntry.objects.filter(job_line__job=job).select_related("recorded_by").order_by("-id")[:100]
        ]
    return data


def assign(user, job, assignee_id) -> Job:
    from core.access import is_staff_member
    from core.models import User

    if assignee_id in (None, ""):
        job.assigned_to = None
    else:
        assignee = User.objects.filter(pk=assignee_id, company=user.company).first()
        if assignee is None or not has_cap(assignee, job.business_id, Cap.PRODUCTION_VIEW):
            fail("Choose a member of this business's production team.", "user")
        job.assigned_to = assignee
    job.save(update_fields=["assigned_to", "updated_at"])
    if job.assigned_to_id:
        publish(
            key=f"job:{job.id}:assigned:{job.assigned_to_id}:{job.updated_at.timestamp():.0f}",
            company=job.business.company,
            business=job.business,
            category=Category.ORDERS,
            title=f"Job {job.number} assigned to you",
            body=f"Order {job.order.number}",
            target_type="job",
            target_id=job.id,
            recipients=[job.assigned_to_id],
            exclude=user.id,
        )
    return job

# ========================================================================
# PRODUCTION & DISPATCH: BUSINESS RULES END
# ========================================================================
