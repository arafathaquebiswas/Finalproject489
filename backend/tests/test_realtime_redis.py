"""Regression: an idle WebSocket must survive the Redis channel layer's blocking read.

channels_redis waits up to 5 s on Redis for the next message; redis-py 8 defaults to a
5 s socket timeout, so with default settings every idle connection died with
redis.exceptions.TimeoutError. The tests run on the in-memory layer, so this one talks to
the development Redis directly (started by scripts/dev.sh) and is skipped without it.
"""

import asyncio

import pytest
from channels_redis.core import RedisChannelLayer
from django.conf import settings
from redis.exceptions import ConnectionError as RedisConnectionError


def test_a_message_after_an_idle_wait_is_delivered():
    async def run():
        layer = RedisChannelLayer(hosts=[settings.REDIS_CHANNEL_HOST])
        channel = await layer.new_channel()

        async def later():
            await asyncio.sleep(6.5)  # longer than both 5 s waits
            await layer.send(channel, {"type": "ping"})

        task = asyncio.create_task(later())
        try:
            return await asyncio.wait_for(layer.receive(channel), 20)
        finally:
            task.cancel()
            await layer.close_pools()

    try:
        message = asyncio.run(run())
    except (RedisConnectionError, OSError):
        pytest.skip("Development Redis is not running (scripts/dev.sh services).")
    assert message["type"] == "ping"
