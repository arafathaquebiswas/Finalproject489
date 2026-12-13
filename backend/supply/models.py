# ========================================================================
# STOCK & PURCHASING: DATABASE TABLES START
# ========================================================================
from django.db import models
from django.db.models import Q

from core.money import MoneyField, QtyField


class Unit(models.TextChoices):
    METRE = "M", "Metres"
    KG = "KG", "Kilograms"
    PIECE = "PCS", "Pieces"


class Supplier(models.Model):
    business = models.ForeignKey("core.Business", on_delete=models.PROTECT, related_name="suppliers")
    name = models.CharField(max_length=200)
    contact_name = models.CharField(max_length=150, blank=True)
    phone = models.CharField(max_length=40, blank=True)
    email = models.EmailField(blank=True)
    address = models.TextField(blank=True)
    created_at = models.DateTimeField(auto_now_add=True)

    class Meta:
        ordering = ["name"]
        constraints = [models.UniqueConstraint(fields=["business", "name"], name="supplier_name_unique")]


class Item(models.Model):
    class Kind(models.TextChoices):
        FABRIC = "FABRIC", "Fabric"
        TRIM = "TRIM", "Trims and accessories"
        PACKAGING = "PACKAGING", "Packaging"
        FINISHED = "FINISHED", "Finished garments"

    business = models.ForeignKey("core.Business", on_delete=models.PROTECT, related_name="items")
    sku = models.CharField(max_length=60)
    name = models.CharField(max_length=200)
    kind = models.CharField(max_length=10, choices=Kind.choices)
    unit = models.CharField(max_length=3, choices=Unit.choices)
    garment = models.ForeignKey("orders.Garment", null=True, blank=True, on_delete=models.PROTECT, related_name="+")
    colour = models.CharField(max_length=60, blank=True)
    size = models.CharField(max_length=30, blank=True)
    created_at = models.DateTimeField(auto_now_add=True)

    class Meta:
        ordering = ["kind", "name"]
        constraints = [models.UniqueConstraint(fields=["business", "sku"], name="item_sku_unique")]


class Location(models.Model):
    business = models.ForeignKey("core.Business", on_delete=models.PROTECT, related_name="locations")
    name = models.CharField(max_length=120)

    class Meta:
        ordering = ["name"]
        constraints = [models.UniqueConstraint(fields=["business", "name"], name="location_name_unique")]


class SupplierBill(models.Model):
    business = models.ForeignKey("core.Business", on_delete=models.PROTECT, related_name="supplier_bills")
    supplier = models.ForeignKey(Supplier, on_delete=models.PROTECT, related_name="bills")
    number = models.CharField(max_length=60)
    bill_date = models.DateField()
    due_date = models.DateField()
    note = models.TextField(blank=True)
    total = MoneyField()
    created_by = models.ForeignKey("core.User", on_delete=models.PROTECT, related_name="+")
    client_ref = models.CharField(max_length=64, blank=True)
    created_at = models.DateTimeField(auto_now_add=True)

    class Meta:
        ordering = ["-bill_date", "-id"]
        constraints = [
            models.UniqueConstraint(fields=["business", "supplier", "number"], name="supplier_bill_number_unique"),
            models.UniqueConstraint(fields=["business", "client_ref"], condition=~Q(client_ref=""), name="supplier_bill_client_ref_unique"),
        ]


class SupplierBillLine(models.Model):
    bill = models.ForeignKey(SupplierBill, on_delete=models.CASCADE, related_name="lines")
    item = models.ForeignKey(Item, on_delete=models.PROTECT, related_name="+")
    quantity = QtyField()
    unit = models.CharField(max_length=3, choices=Unit.choices)
    unit_price = models.DecimalField(max_digits=16, decimal_places=4)
    amount = MoneyField()


class GoodsReceipt(models.Model):
    business = models.ForeignKey("core.Business", on_delete=models.PROTECT, related_name="goods_receipts")
    supplier = models.ForeignKey(Supplier, null=True, blank=True, on_delete=models.PROTECT, related_name="receipts")
    bill = models.ForeignKey(SupplierBill, null=True, blank=True, on_delete=models.PROTECT, related_name="receipts")
    location = models.ForeignKey(Location, on_delete=models.PROTECT, related_name="+")
    received_on = models.DateField()
    received_by = models.ForeignKey("core.User", on_delete=models.PROTECT, related_name="+")
    note = models.TextField(blank=True)
    client_ref = models.CharField(max_length=64, blank=True)
    created_at = models.DateTimeField(auto_now_add=True)

    class Meta:
        ordering = ["-received_on", "-id"]
        constraints = [
            models.UniqueConstraint(fields=["business", "client_ref"], condition=~Q(client_ref=""), name="receipt_client_ref_unique"),
        ]


class GoodsReceiptLine(models.Model):
    receipt = models.ForeignKey(GoodsReceipt, on_delete=models.CASCADE, related_name="lines")
    item = models.ForeignKey(Item, on_delete=models.PROTECT, related_name="+")
    quantity = QtyField()
    unit = models.CharField(max_length=3, choices=Unit.choices)
    unit_cost = models.DecimalField(max_digits=16, decimal_places=4)


class MaterialIssue(models.Model):
    """Material issued from stock to a production job. Its cost becomes the order's cost."""

    business = models.ForeignKey("core.Business", on_delete=models.PROTECT, related_name="material_issues")
    job = models.ForeignKey("production.Job", on_delete=models.PROTECT, related_name="material_issues")
    location = models.ForeignKey(Location, on_delete=models.PROTECT, related_name="+")
    issued_on = models.DateField()
    issued_by = models.ForeignKey("core.User", on_delete=models.PROTECT, related_name="+")
    note = models.TextField(blank=True)
    client_ref = models.CharField(max_length=64, blank=True)
    created_at = models.DateTimeField(auto_now_add=True)

    class Meta:
        ordering = ["-issued_on", "-id"]
        constraints = [
            models.UniqueConstraint(fields=["business", "client_ref"], condition=~Q(client_ref=""), name="issue_client_ref_unique"),
        ]


class MaterialIssueLine(models.Model):
    issue = models.ForeignKey(MaterialIssue, on_delete=models.CASCADE, related_name="lines")
    item = models.ForeignKey(Item, on_delete=models.PROTECT, related_name="+")
    quantity = QtyField()
    unit = models.CharField(max_length=3, choices=Unit.choices)
    unit_cost = models.DecimalField(max_digits=16, decimal_places=4)
    amount = MoneyField()


class SupplierPayment(models.Model):
    business = models.ForeignKey("core.Business", on_delete=models.PROTECT, related_name="supplier_payments")
    supplier = models.ForeignKey(Supplier, on_delete=models.PROTECT, related_name="payments")
    bill = models.ForeignKey(SupplierBill, null=True, blank=True, on_delete=models.PROTECT, related_name="payments")
    amount = MoneyField()
    paid_on = models.DateField()
    method = models.CharField(max_length=40, blank=True)
    reference = models.CharField(max_length=100, blank=True)
    recorded_by = models.ForeignKey("core.User", on_delete=models.PROTECT, related_name="+")
    client_ref = models.CharField(max_length=64, blank=True)
    created_at = models.DateTimeField(auto_now_add=True)

    class Meta:
        ordering = ["-paid_on", "-id"]
        constraints = [
            models.UniqueConstraint(fields=["business", "client_ref"], condition=~Q(client_ref=""), name="supplier_payment_client_ref_unique"),
        ]


class StockMovement(models.Model):
    """Every change to stock. A document line can move stock only once (unique source)."""

    class Kind(models.TextChoices):
        RECEIPT = "RECEIPT", "Goods received"
        ISSUE = "ISSUE", "Issued to production"
        OUTPUT = "OUTPUT", "Packed from production"
        DISPATCH = "DISPATCH", "Dispatched to buyer"
        RETURN = "RETURN", "Returned by buyer"
        ADJUSTMENT = "ADJUSTMENT", "Stock count adjustment"

    business = models.ForeignKey("core.Business", on_delete=models.PROTECT, related_name="stock_movements")
    location = models.ForeignKey(Location, on_delete=models.PROTECT, related_name="+")
    item = models.ForeignKey(Item, on_delete=models.PROTECT, related_name="movements")
    unit = models.CharField(max_length=3, choices=Unit.choices)
    quantity = QtyField()
    unit_cost = models.DecimalField(max_digits=16, decimal_places=4, null=True, blank=True)
    kind = models.CharField(max_length=12, choices=Kind.choices)
    job = models.ForeignKey("production.Job", null=True, blank=True, on_delete=models.PROTECT, related_name="+")
    source_type = models.CharField(max_length=30)
    source_id = models.PositiveBigIntegerField()
    source_line = models.PositiveBigIntegerField(default=0)
    created_by = models.ForeignKey("core.User", null=True, blank=True, on_delete=models.SET_NULL, related_name="+")
    created_at = models.DateTimeField(auto_now_add=True)

    class Meta:
        ordering = ["-id"]
        constraints = [
            models.UniqueConstraint(fields=["source_type", "source_id", "source_line", "kind"], name="stock_movement_once"),
        ]
        indexes = [models.Index(fields=["business", "item", "location"])]

# ========================================================================
# STOCK & PURCHASING: DATABASE TABLES END
# ========================================================================
