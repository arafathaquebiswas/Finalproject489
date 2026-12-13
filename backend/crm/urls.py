# ========================================================================
# BUYERS & MEETINGS: API ADDRESSES START
# ========================================================================
from django.urls import path

from . import views

urlpatterns = [
    path("buyers/", views.buyers),
    path("buyers/<int:account_id>/", views.buyer_detail),
    path("buyers/<int:account_id>/notes/", views.buyer_notes),
    path("buyers/<int:account_id>/customer-login/", views.buyer_customer_login),
    path("meetings/", views.meeting_list),
    path("meetings/conflicts/", views.meeting_conflicts),
    path("meetings/<int:meeting_id>/", views.meeting_detail),
    path("meetings/<int:meeting_id>/<str:action>/", views.meeting_action),
]

# ========================================================================
# BUYERS & MEETINGS: API ADDRESSES END
# ========================================================================
