import json
import uuid
import pytest
from unittest.mock import AsyncMock, MagicMock, patch
from fastapi import HTTPException

from app.presentation.dependencies import check_ai_quota, resolve_org_quota_limits


@pytest.mark.asyncio
async def test_resolve_org_quota_limits_uses_redis_cache_when_present():
    org_id = uuid.uuid4()
    mock_redis = MagicMock()
    mock_redis.get = AsyncMock(return_value=json.dumps({"aiRpmLimit": 250, "aiDailyTokenLimit": 900_000}))

    with patch("app.presentation.dependencies.ai_rate_limiter.get_redis", new=AsyncMock(return_value=mock_redis)):
        rpm, daily = await resolve_org_quota_limits(org_id)

    assert rpm == 250
    assert daily == 900_000


@pytest.mark.asyncio
async def test_check_ai_quota_passes_resolved_org_limits():
    org_id = uuid.uuid4()
    with (
        patch("app.presentation.dependencies.resolve_org_quota_limits", new=AsyncMock(return_value=(120, 500_000))),
        patch("app.presentation.dependencies.ai_rate_limiter.check_and_consume_quota", new_callable=AsyncMock) as mock_check,
    ):
        mock_check.return_value = (True, None)
        await check_ai_quota(org_id=org_id)

    mock_check.assert_awaited_once_with(
        org_id=org_id,
        estimated_tokens=500,
        max_requests_per_minute=120,
        daily_token_limit=500_000,
    )


@pytest.mark.asyncio
async def test_check_ai_quota_raises_429_when_org_quota_exceeded():
    org_id = uuid.uuid4()
    with (
        patch("app.presentation.dependencies.resolve_org_quota_limits", new=AsyncMock(return_value=(5, 1000))),
        patch("app.presentation.dependencies.ai_rate_limiter.check_and_consume_quota", new_callable=AsyncMock) as mock_check,
    ):
        mock_check.return_value = (False, 45)
        with pytest.raises(HTTPException) as exc:
            await check_ai_quota(org_id=org_id)
        assert exc.value.status_code == 429
        assert exc.value.headers == {"Retry-After": "45"}
