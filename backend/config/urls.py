# ========================================================================
# SERVER SETTINGS: API ADDRESSES START
# ========================================================================
from django.urls import include, path

urlpatterns = [
    path("api/v1/", include("core.urls")),
    path("api/v1/", include("crm.urls")),
    path("api/v1/", include("orders.urls")),
    path("api/v1/", include("supply.urls")),
    path("api/v1/", include("production.urls")),
    path("api/v1/", include("sales.urls")),
    path("api/v1/", include("finance.urls")),
    path("api/v1/", include("comms.urls")),
    path("api/v1/", include("notify.urls")),
    path("api/v1/", include("analytics.urls")),
    path("api/v1/", include("safety.urls")),
]

# ========================================================================
# SERVER SETTINGS: API ADDRESSES END
# ========================================================================
