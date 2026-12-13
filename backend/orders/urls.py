# ========================================================================
# CATALOGUE & ORDERS: API ADDRESSES START
# ========================================================================
from django.urls import path, re_path

from . import views

urlpatterns = [
    path("catalog/", views.catalog),
    path("catalog/<int:garment_id>/", views.catalog_detail),
    path("orders/", views.orders),
    path("orders/<int:order_id>/", views.order_detail),
    re_path(r"^orders/(?P<order_id>\d+)/(?P<action>decide|propose|respond|cancel)/$", views.order_action),
]

# ========================================================================
# CATALOGUE & ORDERS: API ADDRESSES END
# ========================================================================
