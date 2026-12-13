# ========================================================================
# INVOICES & PAYMENTS: API ADDRESSES START
# ========================================================================
from django.urls import path

from . import views

urlpatterns = [
    path("invoices/", views.invoices),
    path("invoices/<int:invoice_id>/", views.invoice_detail),
    path("invoices/<int:invoice_id>/credit-notes/", views.credit_notes),
    path("orders/<int:order_id>/invoices/", views.order_invoices),
    path("payments/", views.payments),
    path("statements/", views.statement),
    path("sales/summary/", views.summary),
]

# ========================================================================
# INVOICES & PAYMENTS: API ADDRESSES END
# ========================================================================
