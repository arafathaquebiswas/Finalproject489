# ========================================================================
# SAFETY: API ADDRESSES START
# ========================================================================
from django.urls import path, re_path

from . import views

urlpatterns = [
    path("safety/checklists/", views.checklists),
    path("equipment/", views.equipment),
    path("equipment/lookup/", views.equipment_lookup),
    path("equipment/<int:equipment_id>/", views.equipment_detail),
    path("inspections/", views.inspections),
    path("inspections/<int:inspection_id>/", views.inspection_detail),
    path("hazards/", views.hazards),
    path("hazards/attention/", views.attention),
    path("hazards/<int:hazard_id>/", views.hazard_detail),
    re_path(r"^hazards/(?P<hazard_id>\d+)/(?P<action>assign|resolve|verify|return)/$", views.hazard_action),
]

# ========================================================================
# SAFETY: API ADDRESSES END
# ========================================================================
