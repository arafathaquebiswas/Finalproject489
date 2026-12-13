# ========================================================================
# SIGN IN (TOKENS) START
# ========================================================================
import hashlib
import secrets
from datetime import timedelta

from django.conf import settings
from django.utils import timezone
from rest_framework import authentication, exceptions

from .models import ApiToken


def hash_token(raw: str) -> str:
    return hashlib.sha256(raw.encode("utf-8")).hexdigest()


def issue_token(user, label: str = "") -> str:
    raw = "sst_" + secrets.token_urlsafe(32)
    ApiToken.objects.create(
        user=user,
        key_hash=hash_token(raw),
        label=label[:100],
        expires_at=timezone.now() + timedelta(days=settings.API_TOKEN_DAYS),
    )
    return raw


def user_for_token(raw: str):
    """(user, token) for a valid token, else None. Expiry slides forward with use."""
    if not raw or len(raw) > 200:
        return None
    try:
        token = ApiToken.objects.select_related("user").get(key_hash=hash_token(raw), revoked_at__isnull=True)
    except ApiToken.DoesNotExist:
        return None
    now = timezone.now()
    if token.expires_at <= now or not token.user.is_active:
        return None
    if token.last_used_at is None or now - token.last_used_at > timedelta(hours=1):
        token.last_used_at = now
        token.expires_at = now + timedelta(days=settings.API_TOKEN_DAYS)
        token.save(update_fields=["last_used_at", "expires_at"])
    return token.user, token


def revoke_all(user, except_token=None) -> int:
    qs = ApiToken.objects.filter(user=user, revoked_at__isnull=True)
    if except_token is not None:
        qs = qs.exclude(pk=except_token.pk)
    return qs.update(revoked_at=timezone.now())


class BearerTokenAuthentication(authentication.BaseAuthentication):
    keyword = "Bearer"

    def authenticate(self, request):
        header = authentication.get_authorization_header(request).decode("latin-1")
        if not header:
            return None
        parts = header.split()
        if len(parts) != 2 or parts[0] != self.keyword:
            raise exceptions.AuthenticationFailed("Malformed Authorization header.")
        result = user_for_token(parts[1])
        if result is None:
            raise exceptions.AuthenticationFailed("Your sign-in has expired. Please sign in again.")
        return result

    def authenticate_header(self, request):
        return self.keyword

# ========================================================================
# SIGN IN (TOKENS) END
# ========================================================================
