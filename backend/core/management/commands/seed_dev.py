# ========================================================================
# DEMO DATA (DEV SEED) START
# ========================================================================
"""DEVELOPMENT SEED — never run against a real company's database.

Creates a clearly labelled demo company with two businesses (A and B), one account for
every role, two buyers (one buying from both businesses), catalogues, materials,
suppliers and safety equipment.

Passwords are random. They are written to backend/.dev/seed-credentials.txt (readable
only by you, ignored by git) and are never printed.
"""

import os
import secrets
from pathlib import Path

from django.conf import settings
from django.core.management.base import BaseCommand, CommandError
from django.db import transaction

from core.models import Business, Company, Membership, Role, User
from crm.models import Buyer, BuyerAccount
from orders.models import Garment
from safety.models import Category, Equipment
from supply.models import Item, Location, Supplier, Unit

LABEL = "[DEV SEED]"
CREDENTIALS = Path(settings.BASE_DIR) / ".dev" / "seed-credentials.txt"


class Command(BaseCommand):
    help = "Create the labelled development seed (two businesses, every role). Development only."

    def add_arguments(self, parser):
        parser.add_argument("--allow-without-debug", action="store_true", help="Run even when DJANGO_DEBUG is off.")

    def handle(self, *args, allow_without_debug=False, **options):
        if not settings.DEBUG and not allow_without_debug:
            raise CommandError("seed_dev is for development databases only (DJANGO_DEBUG=1).")
        if Company.objects.exists():
            raise CommandError("This database already has a company. The dev seed needs an empty database.")
        accounts = []

        def make_user(username, name, company, **extra):
            password = secrets.token_urlsafe(12)
            user = User(username=username, display_name=f"{name} {LABEL}", company=company, **extra)
            user.set_password(password)
            user.save()
            accounts.append((username, password, name))
            return user

        with transaction.atomic():
            company = Company.objects.create(name=f"SafeStitch Demo Group {LABEL}", currency="BDT", timezone="Asia/Dhaka")
            a = Business.objects.create(company=company, name="Alpha Knitwear (dev)", code="ALP")
            b = Business.objects.create(company=company, name="Bravo Denim (dev)", code="BRV")
            boss = make_user("dev.boss", "Main Boss", company, is_main_boss=True)

            def member(user, business, role, **flags):
                Membership.objects.create(user=user, business=business, role=role, granted_by=boss, **flags)

            holder_a = make_user("dev.holder.a", "Holder A", company)
            holder_b = make_user("dev.holder.b", "Holder B", company)
            member(holder_a, a, Role.HOLDER)
            member(holder_b, b, Role.HOLDER)
            seller_a1 = make_user("dev.seller.a1", "Seller A1", company)
            seller_a2 = make_user("dev.seller.a2", "Seller A2", company)
            seller_b = make_user("dev.seller.b", "Seller B", company)
            member(seller_a1, a, Role.SELLER)
            member(seller_a2, a, Role.SELLER)
            member(seller_b, b, Role.SELLER)
            ops_a = make_user("dev.ops.a", "Operations A", company)
            ops_b = make_user("dev.ops.b", "Operations B", company)
            safety_a = make_user("dev.safety.a", "Safety reviewer A", company)
            member(ops_a, a, Role.OPERATIONS)
            member(ops_b, b, Role.OPERATIONS, can_verify_safety=True)
            member(safety_a, a, Role.OPERATIONS, can_verify_safety=True)
            member(holder_a, a, Role.SELLER)  # a holder who also sells
            Membership.objects.filter(user=holder_a, business=a, role=Role.HOLDER).update(can_post_imports=True)

            both = Buyer.objects.create(company=company, name=f"Northwind Apparel {LABEL}", contact_name="Northwind buyer", country="Germany", created_by=boss)
            only_a = Buyer.objects.create(company=company, name=f"Lumen Retail {LABEL}", contact_name="Lumen buyer", country="UK", created_by=boss)
            BuyerAccount.objects.create(business=a, buyer=both, assigned_seller=seller_a1, status=BuyerAccount.Status.ACTIVE)
            BuyerAccount.objects.create(business=b, buyer=both, assigned_seller=seller_b, status=BuyerAccount.Status.ACTIVE)
            BuyerAccount.objects.create(business=a, buyer=only_a, assigned_seller=seller_a2, status=BuyerAccount.Status.ACTIVE)
            make_user("dev.buyer.both", "Northwind buyer", company, buyer=both)
            make_user("dev.buyer.a", "Lumen buyer", company, buyer=only_a)

            Garment.objects.create(business=a, style_code="POLO-01", name="Classic pique polo", category="Polo",
                                   sizes=["S", "M", "L", "XL"], colours=["Navy", "White"], base_price="450.00")
            Garment.objects.create(business=a, style_code="TEE-02", name="Crew neck T-shirt", category="T-shirt",
                                   sizes=["S", "M", "L"], colours=["Black", "Grey"], base_price="220.00")
            Garment.objects.create(business=b, style_code="DNM-01", name="Slim fit denim jeans", category="Denim",
                                   sizes=["30", "32", "34", "36"], colours=["Indigo"], base_price="1200.00")

            for biz in (a, b):
                Location.objects.create(business=biz, name="Main store")
                Location.objects.create(business=biz, name="Finished goods")
            Supplier.objects.create(business=a, name=f"Delta Fabrics {LABEL}", contact_name="Sales desk")
            Supplier.objects.create(business=b, name=f"Indigo Mills {LABEL}", contact_name="Sales desk")
            Item.objects.create(business=a, sku="FAB-PQ220", name="Pique fabric 220 gsm", kind=Item.Kind.FABRIC, unit=Unit.METRE)
            Item.objects.create(business=a, sku="TRM-BTN", name="Polo buttons", kind=Item.Kind.TRIM, unit=Unit.PIECE)
            Item.objects.create(business=a, sku="PKG-BAG", name="Poly bag", kind=Item.Kind.PACKAGING, unit=Unit.PIECE)
            Item.objects.create(business=a, sku="FAB-JRS", name="Cotton jersey (by weight)", kind=Item.Kind.FABRIC, unit=Unit.KG)
            Item.objects.create(business=b, sku="FAB-DNM12", name="Denim 12 oz", kind=Item.Kind.FABRIC, unit=Unit.METRE)
            Item.objects.create(business=b, sku="TRM-RVT", name="Copper rivets", kind=Item.Kind.TRIM, unit=Unit.PIECE)

            Equipment.objects.create(business=a, code="FE-001", name="Fire extinguisher (CO2)", category=Category.FIRE, location="Sewing floor, north exit")
            Equipment.objects.create(business=a, code="EP-001", name="Main electrical panel", category=Category.ELECTRICAL, location="Ground floor plant room")
            Equipment.objects.create(business=b, code="FE-001", name="Fire extinguisher (powder)", category=Category.FIRE, location="Washing unit")
            Equipment.objects.create(business=b, code="EP-001", name="Distribution board", category=Category.ELECTRICAL, location="Cutting room")

        CREDENTIALS.parent.mkdir(parents=True, exist_ok=True)
        fd = os.open(CREDENTIALS, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
        with os.fdopen(fd, "w") as fh:
            fh.write(f"# SafeStitch development seed accounts {LABEL}\n# Local test data only. Do not share or commit.\n\n")
            for username, password, name in accounts:
                fh.write(f"{username:18} {password}    # {name}\n")
        os.chmod(CREDENTIALS, 0o600)
        self.stdout.write(self.style.SUCCESS(f"Dev seed created: {len(accounts)} accounts in 2 businesses."))
        self.stdout.write(f"Usernames and passwords were written to {CREDENTIALS} (owner-only). They are not shown here.")

# ========================================================================
# DEMO DATA (DEV SEED) END
# ========================================================================
