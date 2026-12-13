# ========================================================================
# SAFETY: WHO MAY SEE WHAT START
# ========================================================================
"""Who may see safety records.

Staff with safety rights in a business see all its hazards and inspections. Others see
the hazards they reported or own and the inspections they performed, as long as they
still belong to that business. Customers see none.
"""

from django.db.models import Q

from core.access import Cap, business_ids

from .models import Hazard, Inspection


def hazard_qs(user):
    if not user.is_authenticated or user.is_customer:
        return Hazard.objects.none()
    viewing = business_ids(user, Cap.SAFETY_VIEW)
    member = business_ids(user, Cap.VIEW)
    return Hazard.objects.filter(
        Q(business_id__in=viewing) | Q(business_id__in=member) & (Q(reported_by=user) | Q(owner=user))
    )


def inspection_qs(user):
    if not user.is_authenticated or user.is_customer:
        return Inspection.objects.none()
    viewing = business_ids(user, Cap.SAFETY_VIEW)
    member = business_ids(user, Cap.VIEW)
    return Inspection.objects.filter(Q(business_id__in=viewing) | Q(business_id__in=member, inspector=user))


def can_view_hazard(user, hazard_id: int) -> bool:
    return hazard_qs(user).filter(pk=hazard_id).exists()


def can_view_inspection(user, inspection_id: int) -> bool:
    return inspection_qs(user).filter(pk=inspection_id).exists()

# ========================================================================
# SAFETY: WHO MAY SEE WHAT END
# ========================================================================
