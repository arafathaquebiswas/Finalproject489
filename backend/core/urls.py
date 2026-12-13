# ========================================================================
# COMPANY, USERS & ACCESS: API ADDRESSES START
# ========================================================================
from django.urls import path

from . import views

urlpatterns = [
    path("setup/", views.setup),
    path("auth/login/", views.login),
    path("auth/demo-accounts/", views.demo_accounts),
    path("auth/logout/", views.logout),
    path("me/", views.me),
    path("me/password/", views.change_password),
    path("businesses/", views.businesses),
    path("people/", views.people),
    path("staff/", views.staff),
    path("staff/<int:membership_id>/", views.staff_detail),
    path("staff/<int:membership_id>/reset-password/", views.staff_reset_password),
    path("files/", views.upload_file),
    path("files/<uuid:file_id>/", views.download_file),
    path("audit/", views.audit_log),
]

# ========================================================================
# COMPANY, USERS & ACCESS: API ADDRESSES END
# ========================================================================
