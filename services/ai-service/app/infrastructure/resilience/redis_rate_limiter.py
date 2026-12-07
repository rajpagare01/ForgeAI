import time
import uuid
import logging
from datetime import datetime, timezone
from typing import Optional, Tuple
from uuid import UUID
import redis.asyncio as aioredis
from app.core.config import settings

logger = logging.getLogger(__name__)


class RedisAiRateLimiter:
    """
    Redis-backed rate limiter & token meter for AI service:
    1. Sliding-window log per minute (ZREMRANGEBYSCORE, ZCARD, ZADD)
    2. Daily UTC token quota meter per organization (llm:quota:{org_id}:{YYYY-MM-DD})
    Uses an atomic Lua script for check-and-consume with in-memory fallback if Redis is unavailable.
    """

    ATOMIC_RATE_AND_QUOTA_LUA = """
    local rate_key = KEYS[1]
    local quota_key = KEYS[2]
    local now = tonumber(ARGV[1])
    local window_start = tonumber(ARGV[2])
    local member = ARGV[3]
    local max_rpm = tonumber(ARGV[4])
    local estimated_tokens = tonumber(ARGV[5])
    local daily_limit = tonumber(ARGV[6])
    local rate_ttl = tonumber(ARGV[7])
    local quota_ttl = tonumber(ARGV[8])

    redis.call('ZREMRANGEBYSCORE', rate_key, 0, window_start)
    local current_requests = tonumber(redis.call('ZCARD', rate_key))
    if current_requests >= max_rpm then
        return {0, 1}
    end

    local daily_used = tonumber(redis.call('GET', quota_key) or '0')
    if (daily_used + estimated_tokens) > daily_limit then
        return {0, 2}
    end

    redis.call('ZADD', rate_key, now, member)
    redis.call('EXPIRE', rate_key, rate_ttl)
    redis.call('INCRBY', quota_key, estimated_tokens)
    if redis.call('TTL', quota_key) < 0 then
        redis.call('EXPIRE', quota_key, quota_ttl)
    end
    return {1, 0}
    """

    def __init__(self, redis_url: Optional[str] = None):
        self.redis_url = redis_url or settings.REDIS_URL
        self._redis: Optional[aioredis.Redis] = None
        self._local_sliding_window: dict[str, list[float]] = {}
        self._local_daily_tokens: dict[str, int] = {}
        self._local_daily_dates: dict[str, str] = {}
        self._local_window_reset: dict[str, float] = {}

    async def get_redis(self) -> aioredis.Redis:
        if self._redis is None:
            self._redis = aioredis.from_url(
                self.redis_url,
                encoding="utf-8",
                decode_responses=True,
                socket_timeout=2.0,
            )
        return self._redis

    async def close(self):
        if self._redis:
            await self._redis.close()
            self._redis = None

    async def check_and_consume_quota(
        self,
        org_id: UUID,
        estimated_tokens: int = 500,
        max_requests_per_minute: int = 60,
        daily_token_limit: int = 100_000,
    ) -> Tuple[bool, Optional[int]]:
        """
        Validates rate limit and daily quota.
        Returns:
            (allowed: bool, retry_after_seconds: Optional[int])
        """
        now = time.time()
        org_key = str(org_id)
        today_utc = datetime.now(timezone.utc).strftime("%Y-%m-%d")
        rate_key = f"llm:ratelimit:{org_key}"
        quota_key = f"llm:quota:{org_key}:{today_utc}"

        # Try Redis first using an atomic Lua check-and-consume script
        try:
            r = await self.get_redis()
            one_minute_ago = now - 60.0
            member = f"{now}:{uuid.uuid4().hex[:8]}"

            result = await r.eval(
                self.ATOMIC_RATE_AND_QUOTA_LUA,
                2,
                rate_key,
                quota_key,
                now,
                one_minute_ago,
                member,
                max_requests_per_minute,
                estimated_tokens,
                daily_token_limit,
                120,
                90000,
            )

            allowed_flag = int(result[0]) if result else 0
            reason_code = int(result[1]) if result and len(result) > 1 else 0

            if allowed_flag != 1:
                if reason_code == 2:
                    retry_after = 86400 - int(now % 86400)
                    logger.warning(f"Org {org_id} exceeded daily token limit ({daily_token_limit})")
                    return False, max(60, retry_after)
                retry_after = 60 - int(now % 60)
                logger.warning(f"Org {org_id} exceeded RPM limit ({max_requests_per_minute})")
                return False, max(1, retry_after)

            return True, None

        except Exception as e:
            # Fail-safe: Fallback to local in-memory sliding window
            logger.warning(f"Redis unavailable ({e}), falling back to in-memory rate limiter")
            return self._local_fallback_check(org_key, estimated_tokens, max_requests_per_minute, daily_token_limit, now)

    def _local_fallback_check(
        self,
        org_key: str,
        estimated_tokens: int,
        max_rpm: int,
        daily_limit: int,
        now: float,
    ) -> Tuple[bool, Optional[int]]:
        one_min_ago = now - 60.0

        # Filter local timestamps
        timestamps = self._local_sliding_window.get(org_key, [])
        valid_timestamps = [t for t in timestamps if t > one_min_ago]

        if len(valid_timestamps) >= max_rpm:
            return False, 60

        # Daily token counter (reset automatically on UTC date rollover)
        today_utc = datetime.now(timezone.utc).strftime("%Y-%m-%d")
        if self._local_daily_dates.get(org_key) != today_utc:
            self._local_daily_dates[org_key] = today_utc
            self._local_daily_tokens[org_key] = 0

        used = self._local_daily_tokens.get(org_key, 0)
        if used + estimated_tokens > daily_limit:
            return False, 3600

        valid_timestamps.append(now)
        self._local_sliding_window[org_key] = valid_timestamps
        self._local_daily_tokens[org_key] = used + estimated_tokens
        return True, None
