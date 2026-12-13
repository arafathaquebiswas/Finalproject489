# ========================================================================
# DASHBOARD & EXCEL: API ADDRESSES START
# ========================================================================
from django.urls import path

from . import views

urlpatterns = [
    path("dashboard/summary/", views.dashboard_summary),
    path("dashboard/monthly/", views.dashboard_monthly),
    path("dashboard/pieces/", views.dashboard_pieces),
    path("dashboard/outstanding/", views.dashboard_outstanding),
    path("dashboard/records/", views.dashboard_records),
    path("exports/dashboard.xlsx", views.export_dashboard),
    path("exports/invoices.xlsx", views.export_invoices),
    path("exports/expenses.xlsx", views.export_expenses),
    path("datasets/", views.datasets),
    path("datasets/<int:dataset_id>/", views.dataset_detail),
    path("datasets/<int:dataset_id>/sheets/", views.dataset_sheets),
    path("datasets/<int:dataset_id>/sheet/", views.dataset_sheet),
    path("datasets/<int:dataset_id>/rows/", views.dataset_rows),
    path("datasets/<int:dataset_id>/chart/", views.dataset_chart),
    path("datasets/<int:dataset_id>/profit/", views.dataset_profit),
    path("datasets/<int:dataset_id>/post-expenses/", views.dataset_post_expenses),
    path("datasets/<int:dataset_id>/export.xlsx", views.dataset_export),
    path("imports/", views.imports),
]

# ========================================================================
# DASHBOARD & EXCEL: API ADDRESSES END
# ========================================================================
