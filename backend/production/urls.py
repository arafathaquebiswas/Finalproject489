# ========================================================================
# PRODUCTION & DISPATCH: API ADDRESSES START
# ========================================================================
from django.urls import path

from . import views

urlpatterns = [
    path("jobs/", views.jobs),
    path("jobs/<int:job_id>/", views.job_detail),
    path("jobs/<int:job_id>/stages/", views.job_stage),
    path("jobs/<int:job_id>/assign/", views.job_assign),
    path("orders/<int:order_id>/delivery/", views.order_delivery),
    path("orders/<int:order_id>/shipments/", views.order_shipments),
    path("orders/<int:order_id>/returns/", views.order_returns),
]

# ========================================================================
# PRODUCTION & DISPATCH: API ADDRESSES END
# ========================================================================
