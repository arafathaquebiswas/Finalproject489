# ========================================================================
# DASHBOARD & EXCEL: WHO MAY SEE WHAT START
# ========================================================================
from core.access import Cap, business_ids

from .models import Dataset


def dataset_qs(user):
    """Uploaded sheets are shared with everyone who works with sheets in that business."""
    if not user.is_authenticated or user.is_customer:
        return Dataset.objects.none()
    return Dataset.objects.filter(business_id__in=business_ids(user, Cap.SHEETS))


def can_view_dataset(user, dataset_id: int) -> bool:
    return dataset_qs(user).filter(pk=dataset_id).exists()

# ========================================================================
# DASHBOARD & EXCEL: WHO MAY SEE WHAT END
# ========================================================================
