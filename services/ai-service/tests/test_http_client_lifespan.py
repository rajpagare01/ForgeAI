import pytest
from unittest.mock import AsyncMock, MagicMock, patch
from app.core.http_client import HttpClientManager, http_client_manager, get_http_client


@pytest.mark.asyncio
async def test_shared_http_client_lifespan_init_and_close():
    manager = HttpClientManager()
    client1 = manager.init()
    client2 = manager.get_client()

    assert client1 is client2
    assert not client1.is_closed
    assert client1._transport._pool._max_connections == 100
    assert client1._transport._pool._max_keepalive_connections == 20

    await manager.close()
    assert manager._client is None
    assert client1.is_closed


@pytest.mark.asyncio
async def test_fastapi_lifespan_initializes_and_closes_shared_http_client():
    from app.main import app, lifespan
    from app.core.database import db_pool
    from app.workers.index_worker import IndexJobQueue

    fake_pool = MagicMock()
    db_pool._pool = fake_pool
    try:
        with patch.object(db_pool, "init", new_callable=AsyncMock), \
             patch.object(db_pool, "close", new_callable=AsyncMock), \
             patch("app.core.migration_runner.run_migrations", new_callable=AsyncMock), \
             patch.object(IndexJobQueue, "start_worker", new_callable=AsyncMock), \
             patch.object(IndexJobQueue, "stop_worker", new_callable=AsyncMock), \
             patch("app.presentation.dependencies.ai_rate_limiter.close", new_callable=AsyncMock):
            async with lifespan(app):
                pooled = get_http_client()
                assert pooled is http_client_manager._client
                assert not pooled.is_closed

            assert http_client_manager._client is None
            assert pooled.is_closed
    finally:
        db_pool._pool = None
