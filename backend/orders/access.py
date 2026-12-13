# ========================================================================
# CATALOGUE & ORDERS: WHO MAY SEE WHAT START
# ========================================================================
from core.access import Cap, business_ids

from .models import Order


def order_qs(user):
    """Orders a user may see: a customer sees their buyer's orders, staff their businesses'."""
    if not user.is_authenticated:
        return Order.objects.none()
    if user.is_customer:
        return Order.objects.filter(buyer_id=user.buyer_id, business__company_id=user.company_id)
    return Order.objects.filter(business_id__in=business_ids(user, Cap.ORDERS_VIEW))


def can_view_order(user, order_id: int) -> bool:
    return order_qs(user).filter(pk=order_id).exists()

# ========================================================================
# CATALOGUE & ORDERS: WHO MAY SEE WHAT END
# ========================================================================
