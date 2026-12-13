# ========================================================================
# MESSAGES & VIDEO CALL: API ADDRESSES START
# ========================================================================
from django.urls import path, re_path

from . import views

urlpatterns = [
    path("threads/", views.threads),
    path("threads/<int:thread_id>/", views.thread_detail),
    path("threads/<int:thread_id>/messages/", views.messages),
    path("threads/<int:thread_id>/receipts/", views.receipts),
    path("threads/<int:thread_id>/members/", views.members),
    path("threads/<int:thread_id>/leave/", views.leave_thread),
    path("orders/<int:order_id>/thread/", views.order_thread),
    path("calls/", views.call_list),
    path("calls/<int:call_id>/", views.call_detail),
    re_path(r"^calls/(?P<call_id>\d+)/(?P<action>accept|decline|leave|token)/$", views.call_action),
]

# ========================================================================
# MESSAGES & VIDEO CALL: API ADDRESSES END
# ========================================================================
