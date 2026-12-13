# ========================================================================
# SERVER SETTINGS: SERVER ENTRY START
# ========================================================================
import os

from django.core.wsgi import get_wsgi_application

os.environ.setdefault("DJANGO_SETTINGS_MODULE", "config.settings")
application = get_wsgi_application()

# ========================================================================
# SERVER SETTINGS: SERVER ENTRY END
# ========================================================================
