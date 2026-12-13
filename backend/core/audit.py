# ========================================================================
# AUDIT LOG START
# ========================================================================
from .api import jsonable
from .models import AuditEvent


def audit(actor, action: str, target=None, business=None, company=None, **data) -> AuditEvent:
    """Record who did what. Used for decisions, financial corrections, imports and role changes."""
    if company is None:
        company = business.company if business is not None else actor.company
    return AuditEvent.objects.create(
        company=company,
        business=business,
        actor=actor if getattr(actor, "is_authenticated", False) else None,
        action=action,
        target_type=target._meta.label_lower if target is not None else "",
        target_id=str(target.pk) if target is not None else "",
        data=jsonable(data),
    )

# ========================================================================
# AUDIT LOG END
# ========================================================================
