import hmac
import logging
import threading
from typing import Optional
from uuid import UUID, uuid4
import jwt
from jwt import PyJWKClient
from fastapi import Request, HTTPException, Depends
from app.core.config import settings
from app.core.http_client import http_client_manager
from app.infrastructure.resilience.redis_rate_limiter import RedisAiRateLimiter

logger = logging.getLogger(__name__)

# Global rate limiter instance
ai_rate_limiter = RedisAiRateLimiter()
_jwk_client: Optional[PyJWKClient] = None
_jwk_client_uri: Optional[str] = None
_jwk_client_lock = threading.Lock()


def is_production_env() -> bool:
    return (settings.ENVIRONMENT or "").strip().lower() in ("prod", "production")


def _get_jwk_client() -> PyJWKClient:
    global _jwk_client, _jwk_client_uri
    with _jwk_client_lock:
        if _jwk_client is None or _jwk_client_uri != settings.JWK_SET_URI:
            _jwk_client = PyJWKClient(settings.JWK_SET_URI, timeout=5)
            _jwk_client_uri = settings.JWK_SET_URI
        return _jwk_client


def _has_valid_internal_attestation(request: Request) -> bool:
    expected = (settings.INTERNAL_MARKER_EXPECTED or "").strip()
    if not expected:
        return False
    attestation = (request.headers.get(settings.INTERNAL_MARKER_HEADER) or "").strip()
    if not attestation:
        return False
    return hmac.compare_digest(attestation, expected)


def _is_valid_sse_jwt(token_str: str) -> bool:
    if not token_str or token_str.count(".") != 2:
        return False
    try:
        signing_key = _get_jwk_client().get_signing_key_from_jwt(token_str)
        decode_kwargs = {
            "algorithms": ["RS256", "RS384", "RS512"],
            "options": {"require": ["exp", "sub"]},
        }
        if settings.JWT_ISSUER:
            decode_kwargs["issuer"] = settings.JWT_ISSUER
        claims = jwt.decode(token_str, signing_key.key, **decode_kwargs)
        return isinstance(claims, dict) and bool(claims.get("sub"))
    except Exception as e:
        logger.debug("SSE JWT verification failed: %s", e)
        return False


def get_tenant_org_id(request: Request) -> UUID:
    """
    Extracts mandatory gateway-sanitized X-Org-Id or X-Workspace-Id header.
    Query-parameter fallback (workspaceId / organizationId) is restricted strictly
    to SSE stream requests (/events/stream) accompanied by matching attested headers
    or a Bearer / query token.
    Raises HTTP 400 Bad Request if missing or invalid UUID, 401/403 on unauthorized SSE fallback.
    """
    header_org = (request.headers.get(settings.ORG_HEADER_NAME) or "").strip() or None
    header_org_alt = (request.headers.get("X-Organization-Id") or "").strip() or None
    if header_org and header_org_alt and header_org != header_org_alt:
        raise HTTPException(
            status_code=403,
            detail="Conflicting tenant headers 'X-Org-Id' and 'X-Organization-Id'.",
        )
    header_org = header_org or header_org_alt
    header_ws = (request.headers.get("X-Workspace-Id") or "").strip() or None
    scope = (request.headers.get("X-Workspace-Scope") or "").strip().upper() or None

    if scope == "PERSONAL":
        if header_org and header_ws and header_org != header_ws:
            raise HTTPException(
                status_code=403,
                detail="Conflicting X-Org-Id header received for PERSONAL workspace scope.",
            )
        header_val = header_ws or header_org
    elif scope == "ORGANIZATION":
        header_val = header_org or header_ws
    else:
        header_val = header_org or header_ws

    path = request.url.path.rstrip("/")
    is_sse_stream = path.endswith("/events/stream")

    if header_val:
        if is_sse_stream:
            query_org = request.query_params.get("organizationId")
            query_ws = request.query_params.get("workspaceId")
            if query_org and header_org and query_org.strip() != header_org.strip():
                raise HTTPException(
                    status_code=403,
                    detail="Tenant query parameter organizationId does not match attested gateway header.",
                )
            if query_ws and header_ws and query_ws.strip() != header_ws.strip():
                raise HTTPException(
                    status_code=403,
                    detail="Tenant query parameter workspaceId does not match attested gateway header.",
                )
            if query_org and not header_org and query_org.strip() != header_val.strip():
                raise HTTPException(
                    status_code=403,
                    detail="Tenant query parameter organizationId does not match attested gateway header.",
                )
            if query_ws and not header_org and not header_ws and query_ws.strip() != header_val.strip():
                raise HTTPException(
                    status_code=403,
                    detail="Tenant query parameter workspaceId does not match attested gateway header.",
                )
        raw_val = header_org if (is_sse_stream and header_org) else header_val
    elif is_sse_stream:
        query_val = request.query_params.get("workspaceId") or request.query_params.get("organizationId")
        if not query_val:
            raise HTTPException(
                status_code=400,
                detail=f"Missing mandatory tenant header '{settings.ORG_HEADER_NAME}', 'X-Workspace-Id', or SSE query parameter 'workspaceId' / 'organizationId'",
            )
        has_internal_attestation = _has_valid_internal_attestation(request)
        if (settings.ENVIRONMENT or "").strip().lower() in ("prod", "production") and not has_internal_attestation:
            raise HTTPException(
                status_code=401,
                detail="SSE stream query tenant fallback requires attested gateway headers in production.",
            )
        auth_header = request.headers.get("Authorization", "")
        bearer_token = auth_header[7:].strip() if auth_header.startswith("Bearer ") else ""
        query_token = request.query_params.get("token", "").strip()
        has_valid_token = (bool(bearer_token) and _is_valid_sse_jwt(bearer_token)) or (
            bool(query_token) and _is_valid_sse_jwt(query_token)
        )
        if not (has_internal_attestation or has_valid_token):
            raise HTTPException(
                status_code=401,
                detail="SSE stream query tenant fallback requires attested gateway headers or an authentication token.",
            )
        raw_val = query_val
    else:
        raise HTTPException(
            status_code=400,
            detail=f"Missing mandatory tenant header '{settings.ORG_HEADER_NAME}' or 'X-Workspace-Id'",
        )

    try:
        return UUID(raw_val)
    except ValueError:
        raise HTTPException(
            status_code=400,
            detail=f"Invalid UUID format in tenant identifier: {raw_val}",
        )


def get_tenant_user_id(request: Request) -> Optional[UUID]:
    header_val = request.headers.get(settings.USER_HEADER_NAME)
    if not header_val:
        return None
    try:
        return UUID(header_val)
    except ValueError:
        return None


def get_trace_id(request: Request) -> str:
    """
    Extracts W3C traceparent (00-<trace_id>-<span_id>-01) or X-Correlation-Id.
    Defaults to a new 32-hex trace ID.
    """
    traceparent = request.headers.get("traceparent")
    correlation_id = request.headers.get("X-Correlation-Id")

    if traceparent and traceparent.startswith("00-"):
        parts = traceparent.split("-")
        if len(parts) > 1 and len(parts[1]) == 32:
            return parts[1]
    
    if correlation_id:
        clean = correlation_id.replace("-", "")
        if len(clean) == 32:
            return clean
        return clean.ljust(32, "0")[:32]

    # Generate W3C 32-hex trace ID
    return uuid4().hex


async def resolve_org_quota_limits(org_id: UUID) -> tuple[int, int]:
    """
    Resolves organization-specific AI quotas (cached 60s in Redis, fetched from identity-service).
    Falls back cleanly to default (60 RPM, 100,000 tokens/day) when unconfigured or unreachable.
    """
    default_rpm = 60
    default_daily = 100_000
    cache_key = f"ai:org:quota:{org_id}"

    try:
        r = await ai_rate_limiter.get_redis()
        cached = await r.get(cache_key)
        if cached:
            import json
            parsed = json.loads(cached)
            return (
                int(parsed.get("aiRpmLimit", default_rpm)),
                int(parsed.get("aiDailyTokenLimit", default_daily)),
            )
    except Exception as e:
        logger.debug("Redis quota cache read failed for org %s (%s); falling back to identity service", org_id, e)

    try:
        headers = {}
        if settings.FORGEAI_INTERNAL_SECRET:
            headers[settings.INTERNAL_MARKER_HEADER] = settings.FORGEAI_INTERNAL_SECRET
        client = http_client_manager.get_client()
        resp = await client.get(
            f"{settings.IDENTITY_SERVICE_URL.rstrip('/')}/internal/organizations/{org_id}/quotas",
            headers=headers,
            timeout=2.0,
        )
        if resp.status_code == 200:
            data = resp.json()
            rpm = int(data.get("aiRpmLimit", default_rpm))
            daily = int(data.get("aiDailyTokenLimit", default_daily))
            try:
                import json
                r = await ai_rate_limiter.get_redis()
                await r.setex(
                    cache_key,
                    settings.AI_QUOTA_CACHE_TTL_SECONDS,
                    json.dumps({"aiRpmLimit": rpm, "aiDailyTokenLimit": daily}),
                )
            except Exception as e:
                logger.debug("Redis quota cache write failed for org %s (%s)", org_id, e)
            return rpm, daily
    except Exception as e:
        logger.debug(f"Org quota lookup unavailable for {org_id} ({e}); using defaults")

    return default_rpm, default_daily


async def check_ai_quota(org_id: UUID = Depends(get_tenant_org_id)):
    """
    FastAPI dependency enforcing daily token quota and rate limiting.
    Rejects with HTTP 429 Too Many Requests and Retry-After header if exceeded.
    """
    try:
        max_rpm, daily_limit = await resolve_org_quota_limits(org_id)
        allowed, retry_after = await ai_rate_limiter.check_and_consume_quota(
            org_id=org_id,
            estimated_tokens=500,
            max_requests_per_minute=max_rpm,
            daily_token_limit=daily_limit,
        )
        if not allowed:
            raise HTTPException(
                status_code=429,
                detail="AI organizational quota or rate limit exceeded",
                headers={"Retry-After": str(retry_after or 60)},
            )
    except HTTPException:
        raise
    except Exception as e:
        logger.warning(f"Quota check encountered unexpected error: {e}; failing open for availability")


EXEMPT_INTERNAL_PATHS = {
    "/health",
    "/healthz",
    "/api/v1/ai/health",
    "/metrics",
    "/api/v1/ai/metrics",
    "/docs",
    "/openapi.json",
    "/redoc",
}


def verify_internal_attestation(request: Request) -> None:
    """
    Enforces internal service attestation from the API Gateway or trusted internal services (ADV2-006).
    If ENFORCE_INTERNAL_MARKER is enabled, requests lacking the configured internal secret
    are rejected with HTTP 403 Forbidden to protect direct service port exposure.
    Health and observability endpoints are exempted.
    """
    if not settings.ENFORCE_INTERNAL_MARKER:
        return

    path = request.url.path
    if path in EXEMPT_INTERNAL_PATHS or path.endswith("/health") or path.endswith("/healthz"):
        return

    if not _has_valid_internal_attestation(request):
        client_ip = request.client.host if request.client else "unknown"
        logger.warning(
            f"Blocked unattested direct request to {path} from {client_ip} "
            f"(missing or invalid {settings.INTERNAL_MARKER_HEADER})"
        )
        raise HTTPException(
            status_code=403,
            detail="Forbidden: direct service invocation without attested gateway context",
        )

