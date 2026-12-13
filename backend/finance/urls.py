# ========================================================================
# CASHBOOK, EXPENSES & PROFIT: API ADDRESSES START
# ========================================================================
from django.urls import path

from . import views

urlpatterns = [
    path("cashbook/", views.cashbook),
    path("cashbook/<int:entry_id>/reverse/", views.cash_reverse),
    path("expenses/", views.expenses),
    path("expenses/<int:expense_id>/reverse/", views.expense_reverse),
    path("finance/summary/", views.summary),
    path("orders/<int:order_id>/profitability/", views.order_profitability),
]

# ========================================================================
# CASHBOOK, EXPENSES & PROFIT: API ADDRESSES END
# ========================================================================
