# ========================================================================
# STOCK & PURCHASING: API ADDRESSES START
# ========================================================================
from django.urls import path

from . import views

urlpatterns = [
    path("suppliers/", views.suppliers),
    path("items/", views.items),
    path("locations/", views.locations),
    path("supplier-bills/", views.bills),
    path("supplier-bills/<int:bill_id>/", views.bill_detail),
    path("goods-receipts/", views.receipts),
    path("material-issues/", views.issues),
    path("supplier-payments/", views.supplier_payments),
    path("stock/", views.stock),
    path("stock/movements/", views.movements),
]

# ========================================================================
# STOCK & PURCHASING: API ADDRESSES END
# ========================================================================
