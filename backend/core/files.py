# ========================================================================
# PHOTO & FILE STORE START
# ========================================================================
"""Private file storage: uploads are checked, hashed, stored per business and only
readable through the permission check in `can_read`."""

import hashlib

from django.conf import settings
from django.db import IntegrityError, transaction

from .api import fail
from .models import StoredFile

XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
ALLOWED = {
    StoredFile.Purpose.CATALOG: {"image/jpeg", "image/png", "image/webp"},
    StoredFile.Purpose.ORDER: {"image/jpeg", "image/png", "image/webp", "application/pdf"},
    StoredFile.Purpose.MESSAGE: {"image/jpeg", "image/png", "image/webp", "application/pdf", XLSX},
    StoredFile.Purpose.HAZARD: {"image/jpeg", "image/png", "image/webp"},
    StoredFile.Purpose.INSPECTION: {"image/jpeg", "image/png", "image/webp"},
    StoredFile.Purpose.DATASET: {XLSX},
}


def sniff(head: bytes, name: str) -> str | None:
    """Content type from the file's first bytes; the client's claim is not trusted."""
    if head.startswith(b"\xff\xd8\xff"):
        return "image/jpeg"
    if head.startswith(b"\x89PNG\r\n\x1a\n"):
        return "image/png"
    if head[:4] == b"RIFF" and head[8:12] == b"WEBP":
        return "image/webp"
    if head.startswith(b"%PDF-"):
        return "application/pdf"
    if head.startswith(b"PK\x03\x04") and name.lower().endswith(".xlsx"):
        return XLSX
    return None


def save_upload(user, uploaded, purpose: str, business=None, client_ref: str = "") -> StoredFile:
    if purpose not in ALLOWED:
        fail("Unknown file purpose.", "purpose")
    client_ref = (client_ref or "")[:64]
    if client_ref:
        existing = StoredFile.objects.filter(owner=user, client_ref=client_ref).first()
        if existing:
            return existing
    if uploaded.size > settings.MAX_UPLOAD_BYTES:
        fail(f"The file is larger than {settings.MAX_UPLOAD_BYTES // (1024 * 1024)} MB.", "file")
    head = uploaded.read(16)
    uploaded.seek(0)
    content_type = sniff(head, uploaded.name or "")
    if content_type is None or content_type not in ALLOWED[purpose]:
        fail("This type of file is not accepted here.", "file")
    digest = hashlib.sha256()
    for chunk in uploaded.chunks():
        digest.update(chunk)
    uploaded.seek(0)
    record = StoredFile(
        company_id=user.company_id,
        business=business,
        owner=user,
        purpose=purpose,
        original_name=(uploaded.name or "file")[-255:],
        content_type=content_type,
        size=uploaded.size,
        sha256=digest.hexdigest(),
        client_ref=client_ref,
    )
    try:
        with transaction.atomic():
            record.file.save(uploaded.name or "file", uploaded, save=False)
            record.save()
    except IntegrityError:
        return StoredFile.objects.get(owner=user, client_ref=client_ref)
    return record


def attach(file_id, user, ref_type: str, ref_id, business=None, purposes=None) -> StoredFile | None:
    """Link an uploaded file to the record it belongs to. Only the uploader may attach it."""
    if file_id in (None, ""):
        return None
    try:
        f = StoredFile.objects.get(pk=file_id)
    except (StoredFile.DoesNotExist, ValueError, Exception):
        fail("The attached file was not found. Upload it again.", "file")
    if f.owner_id != user.id:
        fail("The attached file was not found. Upload it again.", "file")
    if purposes and f.purpose not in purposes:
        fail("This file cannot be attached here.", "file")
    if business is not None and f.business_id not in (None, business.id):
        fail("The file belongs to another business.", "file")
    if f.ref_type and (f.ref_type != ref_type or f.ref_id != str(ref_id)):
        fail("This file is already attached to another record.", "file")
    f.ref_type, f.ref_id = ref_type, str(ref_id)
    if business is not None:
        f.business = business
    f.save(update_fields=["ref_type", "ref_id", "business"])
    return f


def can_read(user, f: StoredFile) -> bool:
    if not user.is_authenticated or f.company_id != user.company_id:
        return False
    if f.owner_id == user.id:
        return True
    if not f.ref_type:
        return False
    if f.ref_type == "garment":
        return True  # catalogue images are visible to everyone in the company
    if f.ref_type == "order":
        from orders.access import can_view_order

        return can_view_order(user, int(f.ref_id))
    if f.ref_type == "thread":
        from comms.services import can_view_thread

        return can_view_thread(user, int(f.ref_id))
    if f.ref_type == "hazard":
        from safety.access import can_view_hazard

        return can_view_hazard(user, int(f.ref_id))
    if f.ref_type == "inspection":
        from safety.access import can_view_inspection

        return can_view_inspection(user, int(f.ref_id))
    if f.ref_type == "dataset":
        from analytics.access import can_view_dataset

        return can_view_dataset(user, int(f.ref_id))
    return False


def file_brief(f: StoredFile | None):
    if f is None:
        return None
    return {"id": str(f.id), "name": f.original_name, "content_type": f.content_type, "size": f.size}

# ========================================================================
# PHOTO & FILE STORE END
# ========================================================================
