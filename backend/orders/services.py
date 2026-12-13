# ========================================================================
# CATALOGUE & ORDERS: BUSINESS RULES START
# ========================================================================
"""Customer orders, revisions and seller decisions.

Every change locks the order row (SELECT ... FOR UPDATE), checks that the request is
about the current revision, and records an idempotency key. Two sellers acting on the
same revision at the same time therefore produce exactly one decision; the other gets
HTTP 409 with who decided first. A repeated tap with the same key returns the result
of the first tap.
"""

from decimal import Decimal

from django.db import IntegrityError, transaction
from django.utils import timezone
from rest_framework.exceptions import PermissionDenied

from core.access import Cap, has_cap, require, staff_user_ids
from core.api import Conflict, as_date, as_int, company_today, fail, iso, user_brief
from core.audit import audit
from core.files import attach, file_brief
from core.models import StoredFile, User, next_number
from core.money import money, money_str
from core.realtime import send_to_users
from crm.models import BuyerAccount, BuyerNote
from notify.models import Category
from notify.service import publish

from .models import Garment, Order, OrderEvent, OrderLine, OrderRevision

MAX_LINES = 200
RS = OrderRevision.Status


def normalise_lines(business, raw) -> list[dict]:
    if not isinstance(raw, list) or not raw:
        fail("Add at least one garment with a quantity.", "lines")
    if len(raw) > MAX_LINES:
        fail(f"An order can have at most {MAX_LINES} lines.", "lines")
    ids = []
    for item in raw:
        if not isinstance(item, dict):
            fail("Each line needs a garment, colour, size, quantity and price.", "lines")
        ids.append(as_int(item.get("garment"), "lines"))
    garments = {g.id: g for g in Garment.objects.filter(business=business, is_active=True, id__in=ids)}
    seen, lines = set(), []
    for i, item in enumerate(raw, 1):
        g = garments.get(int(item["garment"]))
        if g is None:
            fail(f"Line {i}: this garment is not in this business's catalogue.", "lines")
        colour = str(item.get("colour", "")).strip()
        size = str(item.get("size", "")).strip()
        if g.colours and colour not in g.colours:
            fail(f"Line {i}: choose a colour from {', '.join(g.colours)}.", "lines")
        if g.sizes and size not in g.sizes:
            fail(f"Line {i}: choose a size from {', '.join(g.sizes)}.", "lines")
        try:
            quantity = int(str(item.get("quantity")))
        except (TypeError, ValueError):
            fail(f"Line {i}: the quantity must be a whole number of pieces.", "lines")
        if quantity < 1 or quantity > 10_000_000:
            fail(f"Line {i}: the quantity must be at least 1.", "lines")
        try:
            price = money(item.get("unit_price"))
        except ValueError:
            fail(f"Line {i}: enter the price per piece.", "lines")
        if price <= 0:
            fail(f"Line {i}: the price must be more than zero.", "lines")
        key = (g.id, colour, size)
        if key in seen:
            fail(f"Line {i} repeats a style, colour and size already in the order.", "lines")
        seen.add(key)
        lines.append(
            {
                "garment": g.id,
                "style_code": g.style_code,
                "name": g.name,
                "colour": colour,
                "size": size,
                "quantity": quantity,
                "unit_price": str(price),
                "amount": str(money(price * quantity)),
            }
        )
    return lines


def _totals(lines):
    return sum(l["quantity"] for l in lines), money(sum((Decimal(l["amount"]) for l in lines), Decimal(0)))


def buyer_user_ids(order) -> list[int]:
    return list(User.objects.filter(buyer_id=order.buyer_id, is_active=True).values_list("id", flat=True))


def seller_ids(order) -> list[int]:
    account = BuyerAccount.objects.filter(business_id=order.business_id, buyer_id=order.buyer_id).first()
    if account and account.assigned_seller_id and has_cap(account.assigned_seller, order.business_id, Cap.ORDERS_DECIDE):
        return [account.assigned_seller_id]
    boss_ids = set(User.objects.filter(company_id=order.business.company_id, is_main_boss=True).values_list("id", flat=True))
    return [uid for uid in staff_user_ids(order.business_id, Cap.ORDERS_DECIDE) if uid not in boss_ids]


def _broadcast(order):
    ids = buyer_user_ids(order) + staff_user_ids(order.business_id, Cap.ORDERS_VIEW)
    send_to_users(ids, "order.updated", {"id": order.id, "status": order.status, "revision": order.current_revision})


def _event(order, actor, kind, message, revision=None):
    OrderEvent.objects.create(order=order, actor=actor, kind=kind, revision_number=revision, message=message)


def _money_label(order, value):
    return f"{order.business.company.currency} {money_str(value)}"


def create_order(user, business, data) -> tuple[Order, bool]:
    if not user.is_customer:
        raise PermissionDenied("Orders are placed from a customer account.")
    client_ref = str(data.get("client_ref", ""))[:64]
    if client_ref:
        existing = Order.objects.filter(created_by=user, client_ref=client_ref).first()
        if existing:
            return existing, False
    lines = normalise_lines(business, data.get("lines"))
    delivery = as_date(data.get("delivery_date"), "delivery_date", required=True)
    if delivery < company_today(business.company):
        fail("Choose a delivery date that is not in the past.", "delivery_date")
    total_qty, total_value = _totals(lines)
    try:
        with transaction.atomic():
            BuyerAccount.objects.get_or_create(business=business, buyer=user.buyer)
            order = Order.objects.create(
                business=business,
                buyer=user.buyer,
                number=next_number(business, "order", "ORD"),
                created_by=user,
                client_ref=client_ref,
            )
            rev = OrderRevision.objects.create(
                order=order,
                number=1,
                side=OrderRevision.Side.BUYER,
                proposed_by=user,
                lines=lines,
                total_quantity=total_qty,
                total_value=total_value,
                delivery_date=delivery,
                specification=str(data.get("specification", ""))[:10000],
                note=str(data.get("note", ""))[:2000],
                status=RS.PENDING_SELLER,
                buyer_agreed_by=user,
                buyer_agreed_at=timezone.now(),
            )
            if data.get("sample_file"):
                rev.sample_file = attach(data["sample_file"], user, "order", order.id, business=business, purposes=[StoredFile.Purpose.ORDER])
                rev.save(update_fields=["sample_file"])
            _event(order, user, "SUBMITTED", f"Order submitted: {total_qty} pieces, {_money_label(order, total_value)}.", 1)
            publish(
                key=f"order:{order.id}:submitted",
                company=business.company,
                business=business,
                category=Category.ORDERS,
                title=f"New order {order.number} from {order.buyer.name}",
                body=f"{total_qty} pieces, {_money_label(order, total_value)}, delivery by {delivery.isoformat()}",
                target_type="order",
                target_id=order.id,
                recipients=seller_ids(order),
            )
            _broadcast(order)
    except IntegrityError:
        if client_ref:
            return Order.objects.get(created_by=user, client_ref=client_ref), False
        raise
    return order, True


def _lock(order_id) -> Order:
    return Order.objects.select_for_update(of=("self",)).select_related("business__company", "buyer").get(pk=order_id)


def _current(order) -> OrderRevision:
    return order.revisions.select_related("decided_by").get(number=order.current_revision)


def decide(user, order_id, data) -> Order:
    decision = data.get("decision")
    if decision not in ("confirm", "reject"):
        fail("Choose confirm or reject.", "decision")
    number = as_int(data.get("revision"), "revision")
    key = str(data.get("key", ""))[:64]
    reason = str(data.get("reason", "")).strip()
    if decision == "reject" and not reason:
        fail("Give the buyer a reason for rejecting.", "reason")
    with transaction.atomic():
        order = _lock(order_id)
        require(user, order.business_id, Cap.ORDERS_DECIDE, "Only an authorised seller can decide on orders.")
        if key and order.revisions.filter(decision_key=key, decided_by=user).exists():
            return order  # repeated tap: the first one already took effect
        rev = _current(order)
        if number != rev.number:
            raise Conflict(f"The order now has revision {rev.number}. Review it before deciding.")
        if rev.status in (RS.CONFIRMED, RS.REJECTED):
            who = rev.decided_by.label if rev.decided_by else "another seller"
            raise Conflict(f"Revision {rev.number} was already {rev.status.lower()} by {who}.")
        if rev.status != RS.PENDING_SELLER or rev.buyer_agreed_at is None:
            raise Conflict("This revision is waiting for the buyer's agreement.")
        now = timezone.now()
        rev.decided_by, rev.decided_at, rev.decision_key = user, now, key
        if decision == "confirm":
            rev.status = RS.CONFIRMED
            order.status = Order.Status.CONFIRMED
            order.confirmed_revision = rev
            order.confirmed_at = now
            for line in rev.lines:
                OrderLine.objects.create(
                    order=order,
                    garment_id=line["garment"],
                    style_code=line["style_code"],
                    garment_name=line["name"],
                    colour=line["colour"],
                    size=line["size"],
                    quantity=line["quantity"],
                    unit_price=Decimal(line["unit_price"]),
                )
            message = f"Confirmed revision {rev.number}: {rev.total_quantity} pieces, {_money_label(order, rev.total_value)}."
            title = f"Order {order.number} confirmed"
        else:
            rev.status = RS.REJECTED
            rev.decision_reason = reason
            order.status = Order.Status.REJECTED
            message = f"Rejected revision {rev.number}: {reason}"
            title = f"Order {order.number} rejected"
        rev.save()
        order.save()
        if decision == "confirm":
            from production.services import create_job_for_order

            create_job_for_order(order)
        _event(order, user, "CONFIRMED" if decision == "confirm" else "REJECTED", message, rev.number)
        audit(user, f"order.{'confirmed' if decision == 'confirm' else 'rejected'}", order, business=order.business,
              revision=rev.number, reason=reason, total_value=rev.total_value)
        publish(
            key=f"order:{order.id}:rev:{rev.number}:decision",
            company=order.business.company,
            business=order.business,
            category=Category.DECISIONS,
            title=title,
            body=message,
            target_type="order",
            target_id=order.id,
            recipients=buyer_user_ids(order),
            data={"decision": decision, "revision": rev.number},
        )
        _broadcast(order)
    return order


def propose(user, order_id, data) -> Order:
    """The seller offers different terms. The buyer must agree before final confirmation."""
    number = as_int(data.get("revision"), "revision")
    key = str(data.get("key", ""))[:64]
    with transaction.atomic():
        order = _lock(order_id)
        require(user, order.business_id, Cap.ORDERS_DECIDE, "Only an authorised seller can change the terms.")
        if key and order.revisions.filter(client_key=key).exists():
            return order
        rev = _current(order)
        if number != rev.number:
            raise Conflict(f"The order now has revision {rev.number}. Review it first.")
        if rev.status != RS.PENDING_SELLER:
            raise Conflict("Only an offer waiting for the seller can be revised.")
        lines = normalise_lines(order.business, data.get("lines") or rev.lines)
        delivery = as_date(data.get("delivery_date"), "delivery_date") or rev.delivery_date
        note = str(data.get("note", "")).strip()
        if not note:
            fail("Explain the change to the buyer.", "note")
        total_qty, total_value = _totals(lines)
        rev.status = RS.SUPERSEDED
        rev.save(update_fields=["status"])
        new = OrderRevision.objects.create(
            order=order,
            number=rev.number + 1,
            side=OrderRevision.Side.SELLER,
            proposed_by=user,
            lines=lines,
            total_quantity=total_qty,
            total_value=total_value,
            delivery_date=delivery,
            specification=rev.specification,
            sample_file=rev.sample_file,
            note=note[:2000],
            status=RS.PENDING_BUYER,
            client_key=key,
        )
        order.current_revision = new.number
        order.status = Order.Status.AWAITING_BUYER
        order.save()
        _event(order, user, "REVISION_PROPOSED", f"Seller proposed revision {new.number}: {note}", new.number)
        audit(user, "order.revision_proposed", order, business=order.business, revision=new.number, total_value=total_value)
        publish(
            key=f"order:{order.id}:rev:{new.number}:proposed",
            company=order.business.company,
            business=order.business,
            category=Category.DECISIONS,
            title=f"New terms for order {order.number}",
            body=f"{total_qty} pieces, {_money_label(order, total_value)}, delivery {delivery.isoformat()}. {note}",
            target_type="order",
            target_id=order.id,
            recipients=buyer_user_ids(order),
        )
        _broadcast(order)
    return order


def respond(user, order_id, data) -> Order:
    """The buyer agrees to, declines, or counters the seller's revision."""
    response = data.get("response")
    if response not in ("accept", "decline", "counter"):
        fail("Choose accept, decline or counter.", "response")
    number = as_int(data.get("revision"), "revision")
    key = str(data.get("key", ""))[:64]
    with transaction.atomic():
        order = _lock(order_id)
        if not user.is_customer or order.buyer_id != user.buyer_id:
            raise PermissionDenied("Only the buyer can answer the seller's terms.")
        if key and order.revisions.filter(client_key=key).exists():
            return order
        rev = _current(order)
        if number != rev.number:
            raise Conflict(f"The order now has revision {rev.number}.")
        if response == "accept" and rev.status == RS.PENDING_SELLER and rev.buyer_agreed_at:
            return order  # already agreed (repeated tap)
        if rev.status != RS.PENDING_BUYER:
            raise Conflict("These terms are not waiting for your answer.")
        if response == "accept":
            rev.buyer_agreed_by, rev.buyer_agreed_at = user, timezone.now()
            rev.status = RS.PENDING_SELLER
            rev.save()
            order.status = Order.Status.PENDING
            message, title = f"Buyer agreed to revision {rev.number}.", f"{order.buyer.name} agreed to the new terms"
        elif response == "decline":
            rev.status = RS.DECLINED
            rev.decision_reason = str(data.get("reason", ""))
            rev.save()
            order.status = Order.Status.CANCELLED
            message, title = f"Buyer declined revision {rev.number}. {rev.decision_reason}".strip(), f"{order.buyer.name} declined the new terms"
        else:
            lines = normalise_lines(order.business, data.get("lines") or rev.lines)
            delivery = as_date(data.get("delivery_date"), "delivery_date") or rev.delivery_date
            total_qty, total_value = _totals(lines)
            rev.status = RS.SUPERSEDED
            rev.save()
            new = OrderRevision.objects.create(
                order=order,
                number=rev.number + 1,
                side=OrderRevision.Side.BUYER,
                proposed_by=user,
                lines=lines,
                total_quantity=total_qty,
                total_value=total_value,
                delivery_date=delivery,
                specification=rev.specification,
                sample_file=rev.sample_file,
                note=str(data.get("note", ""))[:2000],
                status=RS.PENDING_SELLER,
                buyer_agreed_by=user,
                buyer_agreed_at=timezone.now(),
                client_key=key,
            )
            order.current_revision = new.number
            order.status = Order.Status.PENDING
            message, title = f"Buyer sent a counter-offer as revision {new.number}.", f"Counter-offer on order {order.number}"
        order.save()
        _event(order, user, f"BUYER_{response.upper()}", message, order.current_revision)
        publish(
            key=f"order:{order.id}:rev:{order.current_revision}:buyer-{response}",
            company=order.business.company,
            business=order.business,
            category=Category.DECISIONS,
            title=title,
            body=message,
            target_type="order",
            target_id=order.id,
            recipients=seller_ids(order),
        )
        _broadcast(order)
    return order


def cancel(user, order_id, data) -> Order:
    with transaction.atomic():
        order = _lock(order_id)
        if not user.is_customer or order.buyer_id != user.buyer_id:
            raise PermissionDenied("Sellers reject an order instead of cancelling it.")
        if order.status == Order.Status.CANCELLED:
            return order
        if order.status not in (Order.Status.PENDING, Order.Status.AWAITING_BUYER):
            raise Conflict("A confirmed or closed order cannot be cancelled here. Message the seller.")
        rev = _current(order)
        rev.status = RS.CANCELLED
        rev.save(update_fields=["status"])
        order.status = Order.Status.CANCELLED
        order.save()
        reason = str(data.get("reason", "")).strip()
        _event(order, user, "CANCELLED", f"Buyer cancelled the order. {reason}".strip(), rev.number)
        publish(
            key=f"order:{order.id}:cancelled",
            company=order.business.company,
            business=order.business,
            category=Category.DECISIONS,
            title=f"Order {order.number} cancelled by the buyer",
            body=reason,
            target_type="order",
            target_id=order.id,
            recipients=seller_ids(order),
        )
        _broadcast(order)
    return order


# ---------------------------------------------------------------- payloads


def garment_payload(g: Garment) -> dict:
    return {
        "id": g.id,
        "business": g.business_id,
        "style_code": g.style_code,
        "name": g.name,
        "description": g.description,
        "category": g.category,
        "sizes": g.sizes,
        "colours": g.colours,
        "base_price": money_str(g.base_price),
        "image": file_brief(g.image),
        "is_active": g.is_active,
    }


def revision_payload(rev: OrderRevision) -> dict:
    return {
        "number": rev.number,
        "side": rev.side,
        "status": rev.status,
        "status_label": rev.get_status_display(),
        "lines": rev.lines,
        "total_quantity": rev.total_quantity,
        "total_value": money_str(rev.total_value),
        "delivery_date": iso(rev.delivery_date),
        "specification": rev.specification,
        "sample_file": file_brief(rev.sample_file),
        "note": rev.note,
        "proposed_by": user_brief(rev.proposed_by),
        "created_at": iso(rev.created_at),
        "buyer_agreed_by": user_brief(rev.buyer_agreed_by),
        "buyer_agreed_at": iso(rev.buyer_agreed_at),
        "decided_by": user_brief(rev.decided_by),
        "decided_at": iso(rev.decided_at),
        "decision_reason": rev.decision_reason,
    }


def line_payload(line: OrderLine) -> dict:
    return {
        "id": line.id,
        "garment": line.garment_id,
        "style_code": line.style_code,
        "name": line.garment_name,
        "colour": line.colour,
        "size": line.size,
        "quantity": line.quantity,
        "unit_price": money_str(line.unit_price),
        "amount": money_str(line.unit_price * line.quantity),
    }


def order_payload(order: Order, user, detail: bool = False) -> dict:
    revisions = list(order.revisions.all())
    current = next((r for r in revisions if r.number == order.current_revision), revisions[-1] if revisions else None)
    data = {
        "id": order.id,
        "number": order.number,
        "business": {"id": order.business_id, "name": order.business.name},
        "buyer": {"id": order.buyer_id, "name": order.buyer.name},
        "status": order.status,
        "status_label": order.get_status_display(),
        "current_revision": order.current_revision,
        "awaiting": "SELLER" if current and current.status == RS.PENDING_SELLER else "BUYER" if current and current.status == RS.PENDING_BUYER else None,
        "total_quantity": current.total_quantity if current else 0,
        "total_value": money_str(current.total_value) if current else None,
        "currency": order.business.company.currency,
        "delivery_date": iso(current.delivery_date) if current else None,
        "created_by": user_brief(order.created_by),
        "created_at": iso(order.created_at),
        "confirmed_at": iso(order.confirmed_at),
    }
    if not detail:
        return data
    staff = not user.is_customer
    data["revisions"] = [revision_payload(r) for r in revisions]
    data["lines"] = [line_payload(l) for l in order.lines.all()]
    data["events"] = [
        {"kind": e.kind, "revision": e.revision_number, "message": e.message, "actor": user_brief(e.actor), "created_at": iso(e.created_at)}
        for e in order.events.select_related("actor")
    ]
    data["can_decide"] = staff and has_cap(user, order.business_id, Cap.ORDERS_DECIDE) and current is not None and current.status == RS.PENDING_SELLER
    data["can_propose"] = data["can_decide"]
    data["can_respond"] = user.is_customer and current is not None and current.status == RS.PENDING_BUYER
    data["can_cancel"] = user.is_customer and order.status in (Order.Status.PENDING, Order.Status.AWAITING_BUYER)
    if order.status == Order.Status.CONFIRMED:
        from production.services import delivery_summary

        detailed = staff and has_cap(user, order.business_id, Cap.PRODUCTION_VIEW)
        data["delivery"] = delivery_summary(order, detailed=detailed)
        if user.is_customer or has_cap(user, order.business_id, Cap.SALES_VIEW):
            from sales.services import order_sales_summary

            data["sales"] = order_sales_summary(order)
        if staff and has_cap(user, order.business_id, Cap.FINANCE_VIEW):
            from finance.reports import order_profitability

            data["profitability"] = order_profitability(order)
    if staff:
        data["notes"] = [
            {"id": n.id, "body": n.body, "author": user_brief(n.author), "created_at": iso(n.created_at)}
            for n in BuyerNote.objects.filter(order=order).select_related("author")[:50]
        ]
    return data

# ========================================================================
# CATALOGUE & ORDERS: BUSINESS RULES END
# ========================================================================
