# ========================================================================
# BUYERS & MEETINGS: WHO MAY SEE WHAT START
# ========================================================================
from django.db.models import Q

from core.access import Cap, business_ids

from .models import BuyerAccount, Meeting


def account_qs(user):
    if user.is_customer:
        return BuyerAccount.objects.filter(buyer_id=user.buyer_id)
    return BuyerAccount.objects.filter(business_id__in=business_ids(user, Cap.CRM))


def meeting_qs(user):
    if user.is_customer:
        return Meeting.objects.filter(buyer_id=user.buyer_id)
    crm = business_ids(user, Cap.CRM)
    return Meeting.objects.filter(Q(business_id__in=crm) | Q(participants__user=user)).distinct()

# ========================================================================
# BUYERS & MEETINGS: WHO MAY SEE WHAT END
# ========================================================================
