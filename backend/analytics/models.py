# ========================================================================
# DASHBOARD & EXCEL: DATABASE TABLES START
# ========================================================================
"""Uploaded workbooks for analysis, and the history of rows posted to the accounts.

A dataset is analysis data only: charts drawn from it never change the official
figures. Rows reach the accounts only through an ImportBatch, which needs posting
permission, gives every row a stable id and is refused when the same content was
posted before (even from a renamed copy of the file).
"""

from django.db import models

from core.money import MoneyField


class Dataset(models.Model):
    class Status(models.TextChoices):
        UPLOADED = "UPLOADED", "Choose a sheet"
        READY = "READY", "Ready"

    business = models.ForeignKey("core.Business", on_delete=models.PROTECT, related_name="datasets")
    name = models.CharField(max_length=200)
    file = models.ForeignKey("core.StoredFile", on_delete=models.PROTECT, related_name="+")
    file_sha256 = models.CharField(max_length=64, db_index=True)
    sheet_names = models.JSONField(default=list)
    sheet_name = models.CharField(max_length=100, blank=True)
    header_row = models.PositiveIntegerField(default=1)
    columns = models.JSONField(default=list)
    row_count = models.PositiveIntegerField(default=0)
    error_count = models.PositiveIntegerField(default=0)
    formula_count = models.PositiveIntegerField(default=0)
    truncated = models.BooleanField(default=False)
    status = models.CharField(max_length=10, choices=Status.choices, default=Status.UPLOADED)
    created_by = models.ForeignKey("core.User", on_delete=models.PROTECT, related_name="+")
    created_at = models.DateTimeField(auto_now_add=True)
    updated_at = models.DateTimeField(auto_now=True)

    class Meta:
        ordering = ["-created_at"]


class DatasetRow(models.Model):
    """One sheet row. `values` follows `Dataset.columns`; each cell is None or a
    one-key object: {"n": "12.50"} number, {"d": "2026-01-31"} date, {"s": "text"}."""

    dataset = models.ForeignKey(Dataset, on_delete=models.CASCADE, related_name="rows")
    row_number = models.PositiveIntegerField()
    values = models.JSONField()
    errors = models.JSONField(default=list)

    class Meta:
        ordering = ["row_number"]
        constraints = [models.UniqueConstraint(fields=["dataset", "row_number"], name="dataset_row_unique")]


class ImportBatch(models.Model):
    class Target(models.TextChoices):
        EXPENSES = "EXPENSES", "Operating expenses"

    business = models.ForeignKey("core.Business", on_delete=models.PROTECT, related_name="import_batches")
    dataset = models.ForeignKey(Dataset, on_delete=models.PROTECT, related_name="imports")
    target = models.CharField(max_length=10, choices=Target.choices)
    content_hash = models.CharField(max_length=64)
    file_sha256 = models.CharField(max_length=64)
    original_name = models.CharField(max_length=255)
    sheet_name = models.CharField(max_length=100)
    mapping = models.JSONField(default=dict)
    rows_total = models.PositiveIntegerField(default=0)
    rows_posted = models.PositiveIntegerField(default=0)
    rows_duplicate = models.PositiveIntegerField(default=0)
    rows_rejected = models.PositiveIntegerField(default=0)
    total_posted = MoneyField()
    rejected = models.JSONField(default=list)
    posted_by = models.ForeignKey("core.User", on_delete=models.PROTECT, related_name="+")
    posted_at = models.DateTimeField(auto_now_add=True)

    class Meta:
        ordering = ["-posted_at"]
        constraints = [
            models.UniqueConstraint(fields=["business", "target", "content_hash"], name="import_content_unique"),
        ]

# ========================================================================
# DASHBOARD & EXCEL: DATABASE TABLES END
# ========================================================================
