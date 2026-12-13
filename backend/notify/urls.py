# ========================================================================
# NOTIFICATIONS: API ADDRESSES START
# ========================================================================
from django.urls import path

from . import views

urlpatterns = [
    path("notifications/", views.inbox),
    path("notifications/read/", views.mark_read),
    path("notifications/preferences/", views.preferences),
    path("devices/", views.devices),
]

# ========================================================================
# NOTIFICATIONS: API ADDRESSES END
# ========================================================================
