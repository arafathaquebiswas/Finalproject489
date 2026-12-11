"""Test settings: tests run against the project's PostgreSQL (a separate test database
is created and dropped by pytest-django), with an in-memory channel layer and private
media in a temporary folder."""

import os
import tempfile

os.environ.setdefault("SAFESTITCH_TESTING", "1")
os.environ.setdefault("DJANGO_DEBUG", "1")
os.environ.setdefault("PRIVATE_MEDIA_ROOT", tempfile.mkdtemp(prefix="safestitch-test-media-"))
os.environ.setdefault("LIVEKIT_API_KEY", "test-key")
os.environ.setdefault("LIVEKIT_API_SECRET", "test-secret-that-is-long-enough-for-hs256-signing")
os.environ.setdefault("LIVEKIT_API_URL", "")
