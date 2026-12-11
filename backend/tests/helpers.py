"""A two-business company with every role, and API helpers for the acceptance tests."""

import datetime as dt
import itertools
import uuid
from decimal import Decimal
from types import SimpleNamespace

from rest_framework.test import APIClient

from core.auth import issue_token
from core.models import Business, Company, Membership, Role, User
from crm.models import Buyer, BuyerAccount
from orders.models import Garment
from production.models import Job
from safety.models import Category, Equipment
from supply.models import Item, Location, Supplier, Unit

_seq = itertools.count(1)


def api(user) -> APIClient:
    client = APIClient()
    client.credentials(HTTP_AUTHORIZATION=f"Bearer {issue_token(user, 'test')}")
    client.user = user
    return client


def build_world():
    # Transactional tests flush every table, including rows created by data migrations.
    from safety.checklists import SEED
    from safety.models import ChecklistVersion

    for category, version, title, items in SEED:
        ChecklistVersion.objects.get_or_create(category=category, version=version, defaults={"title": title, "items": items})
    w = SimpleNamespace()
    w.company = Company.objects.create(name="Test Group", currency="BDT", timezone="Asia/Dhaka")
    w.a = Business.objects.create(company=w.company, name="Alpha", code="ALP")
    w.b = Business.objects.create(company=w.company, name="Bravo", code="BRV")

    def user(name, **extra):
        u = User(username=name, display_name=name.replace("_", " ").title(), company=w.company, **extra)
        u.set_password("Correct-Horse-Battery-9")
        u.save()
        return u

    w.boss = user("boss", is_main_boss=True)

    def member(u, business, role, **flags):
        Membership.objects.create(user=u, business=business, role=role, granted_by=w.boss, **flags)
        return u

    w.holder_a = member(user("holder_a"), w.a, Role.HOLDER, can_post_imports=True)
    w.holder_b = member(user("holder_b"), w.b, Role.HOLDER)
    w.seller_a1 = member(user("seller_a1"), w.a, Role.SELLER)
    w.seller_a2 = member(user("seller_a2"), w.a, Role.SELLER)
    w.seller_b = member(user("seller_b"), w.b, Role.SELLER)
    w.ops_a = member(user("ops_a"), w.a, Role.OPERATIONS)
    w.verifier_a = member(user("verifier_a"), w.a, Role.OPERATIONS, can_verify_safety=True)
    w.ops_b = member(user("ops_b"), w.b, Role.OPERATIONS)

    w.buyer_both = Buyer.objects.create(company=w.company, name="Northwind")
    w.buyer_a = Buyer.objects.create(company=w.company, name="Lumen")
    BuyerAccount.objects.create(business=w.a, buyer=w.buyer_both, assigned_seller=w.seller_a1)
    BuyerAccount.objects.create(business=w.b, buyer=w.buyer_both, assigned_seller=w.seller_b)
    BuyerAccount.objects.create(business=w.a, buyer=w.buyer_a, assigned_seller=w.seller_a2)
    w.cust_both = user("cust_both", buyer=w.buyer_both)
    w.cust_a = user("cust_a", buyer=w.buyer_a)

    w.polo = Garment.objects.create(business=w.a, style_code="POLO-01", name="Polo", sizes=["M", "L"], colours=["Navy"], base_price="450")
    w.denim = Garment.objects.create(business=w.b, style_code="DNM-01", name="Denim", sizes=["32"], colours=["Indigo"], base_price="1200")
    for biz in (w.a, w.b):
        Location.objects.create(business=biz, name="Main store")
    w.store_a = Location.objects.get(business=w.a, name="Main store")
    w.store_b = Location.objects.get(business=w.b, name="Main store")
    w.fabric_a = Item.objects.create(business=w.a, sku="FAB", name="Pique fabric", kind=Item.Kind.FABRIC, unit=Unit.METRE)
    w.supplier_a = Supplier.objects.create(business=w.a, name="Delta Fabrics")
    w.extinguisher_a = Equipment.objects.create(business=w.a, code="FE-001", name="Extinguisher", category=Category.FIRE, location="North exit")
    return w


def place_order(customer, business, garment, quantity, price, colour=None, size=None):
    client = api(customer)
    r = client.post(
        "/api/v1/orders/",
        {
            "business": business.id,
            "client_ref": f"order-{next(_seq)}",
            "delivery_date": (dt.date.today() + dt.timedelta(days=60)).isoformat(),
            "lines": [
                {
                    "garment": garment.id,
                    "colour": colour or garment.colours[0],
                    "size": size or garment.sizes[0],
                    "quantity": quantity,
                    "unit_price": str(price),
                }
            ],
        },
        format="json",
    )
    assert r.status_code == 201, r.content
    return r.json()


def confirm(seller, order_id, revision=1):
    r = api(seller).post(
        f"/api/v1/orders/{order_id}/decide/", {"decision": "confirm", "revision": revision, "key": str(uuid.uuid4())}, format="json"
    )
    assert r.status_code == 200, r.content
    return r.json()


def produce_and_pack(ops, order_id, pieces):
    job = Job.objects.get(order_id=order_id)
    line = job.lines.first()
    client = api(ops)
    for stage in ("CUTTING", "SEWING", "FINISHING", "PACKING"):
        r = client.post(f"/api/v1/jobs/{job.id}/stages/", {"stage": stage, "quantity": pieces, "job_line": line.id}, format="json")
        assert r.status_code in (200, 201), r.content
    return job


def dispatch(user, order_id, order_line_id, pieces, client_ref=None):
    r = api(user).post(
        f"/api/v1/orders/{order_id}/shipments/",
        {"lines": [{"order_line": order_line_id, "quantity": pieces}], "client_ref": client_ref or f"ship-{next(_seq)}"},
        format="json",
    )
    return r


def money(value) -> Decimal:
    return Decimal(str(value))
