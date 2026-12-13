# ========================================================================
# LIVE CONNECTION SIGN IN START
# ========================================================================
"""WebSocket sign-in: the same Bearer token as the REST API, sent as a header.

Tokens are never accepted in the query string, so they do not end up in access logs.
"""

from channels.db import database_sync_to_async
from channels.middleware import BaseMiddleware
from django.contrib.auth.models import AnonymousUser

from .auth import user_for_token


@database_sync_to_async
def _user_for(raw):
    result = user_for_token(raw)
    return result[0] if result else AnonymousUser()


class TokenAuthMiddleware(BaseMiddleware):
    async def __call__(self, scope, receive, send):
        scope = dict(scope)
        raw = None
        for name, value in scope.get("headers", []):
            if name == b"authorization":
                parts = value.decode("latin-1").split()
                if len(parts) == 2 and parts[0] == "Bearer":
                    raw = parts[1]
        scope["user"] = await _user_for(raw) if raw else AnonymousUser()
        return await super().__call__(scope, receive, send)

# ========================================================================
# LIVE CONNECTION SIGN IN END
# ========================================================================
