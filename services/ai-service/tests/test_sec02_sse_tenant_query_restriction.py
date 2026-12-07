import time
from unittest.mock import MagicMock, patch
import jwt
import pytest
from uuid import UUID, uuid4
from cryptography.hazmat.primitives.asymmetric import rsa
from fastapi import HTTPException
from fastapi.testclient import TestClient
from starlette.requests import Request
from app.main import app
from app.core.config import settings
from app.presentation.dependencies import get_tenant_org_id


def _make_request(path: str, headers: dict[str, str] | None = None, query: str = "") -> Request:
    raw_headers = [
        (k.lower().encode("latin-1"), v.encode("latin-1"))
        for k, v in (headers or {}).items()
    ]
    scope = {
        "type": "http",
        "method": "GET",
        "path": path,
        "query_string": query.encode("latin-1"),
        "headers": raw_headers,
    }
    return Request(scope)


@pytest.fixture
def test_client():
    return TestClient(app)


def test_sec02_rest_endpoint_rejects_query_param_tenant_bypass(test_client):
    """SEC-02: Non-SSE REST endpoints must reject workspaceId/organizationId query fallback with 400."""
    ws_id = str(uuid4())
    org_id = str(uuid4())

    resp_ws = test_client.post(
        f"/api/v1/ai/search?workspaceId={ws_id}",
        json={"query": "auth"},
        headers={settings.INTERNAL_MARKER_HEADER: settings.INTERNAL_MARKER_EXPECTED},
    )
    assert resp_ws.status_code == 400
    assert "tenant header" in resp_ws.json().get("detail", "")

    resp_org = test_client.post(
        f"/api/v1/ai/search?organizationId={org_id}",
        json={"query": "auth"},
        headers={settings.INTERNAL_MARKER_HEADER: settings.INTERNAL_MARKER_EXPECTED},
    )
    assert resp_org.status_code == 400
    assert "tenant header" in resp_org.json().get("detail", "")


def test_sec02_sse_endpoint_without_attestation_returns_403(test_client):
    """SEC-02: SSE stream without internal attestation marker is blocked with 403."""
    ws_id = str(uuid4())
    resp = test_client.get(f"/api/v1/ai/events/stream?workspaceId={ws_id}")
    assert resp.status_code == 403


def test_sec02_sse_query_fallback_requires_attestation_or_token():
    """SEC-02: Direct query-param fallback on /events/stream rejects unattested/tokenless and forged JWT requests."""
    ws_id = str(uuid4())
    req_unauth = _make_request("/api/v1/ai/events/stream", query=f"workspaceId={ws_id}")
    with pytest.raises(HTTPException) as exc:
        get_tenant_org_id(req_unauth)
    assert exc.value.status_code == 401

    req_attested = _make_request(
        "/api/v1/ai/events/stream",
        headers={settings.INTERNAL_MARKER_HEADER: settings.INTERNAL_MARKER_EXPECTED},
        query=f"workspaceId={ws_id}",
    )
    assert get_tenant_org_id(req_attested) == UUID(ws_id)

    private_key = rsa.generate_private_key(public_exponent=65537, key_size=2048)
    public_key = private_key.public_key()
    wrong_key = rsa.generate_private_key(public_exponent=65537, key_size=2048)

    valid_token = jwt.encode(
        {"sub": str(uuid4()), "exp": int(time.time()) + 300},
        private_key,
        algorithm="RS256",
        headers={"kid": "test-key-1"},
    )
    expired_token = jwt.encode(
        {"sub": str(uuid4()), "exp": int(time.time()) - 60},
        private_key,
        algorithm="RS256",
        headers={"kid": "test-key-1"},
    )
    forged_sig_token = jwt.encode(
        {"sub": str(uuid4()), "exp": int(time.time()) + 300},
        wrong_key,
        algorithm="RS256",
        headers={"kid": "test-key-1"},
    )
    unsigned_token = "eyJhbGciOiJub25lIn0.eyJzdWIiOiJ1c2VyLTEifQ.sig"

    mock_jwk_client = MagicMock()
    mock_jwk_client.get_signing_key_from_jwt.return_value = MagicMock(key=public_key)

    with patch("app.presentation.dependencies._get_jwk_client", return_value=mock_jwk_client):
        req_bearer = _make_request(
            "/api/v1/ai/events/stream",
            headers={"Authorization": f"Bearer {valid_token}"},
            query=f"workspaceId={ws_id}",
        )
        assert get_tenant_org_id(req_bearer) == UUID(ws_id)

        req_query_token = _make_request(
            "/api/v1/ai/events/stream",
            query=f"workspaceId={ws_id}&token={valid_token}",
        )
        assert get_tenant_org_id(req_query_token) == UUID(ws_id)

        for bad_token in ("valid.jwt.token", unsigned_token, forged_sig_token, expired_token):
            req_bad = _make_request(
                "/api/v1/ai/events/stream",
                headers={"Authorization": f"Bearer {bad_token}"},
                query=f"workspaceId={ws_id}",
            )
            with pytest.raises(HTTPException) as bad_exc:
                get_tenant_org_id(req_bad)
            assert bad_exc.value.status_code == 401


def test_sec02_sse_rejects_header_and_query_tenant_mismatch(test_client):
    """SEC-02: SSE stream rejects mismatched attested header vs query parameter with 403."""
    attested_ws = str(uuid4())
    victim_ws = str(uuid4())

    resp = test_client.get(
        f"/api/v1/ai/events/stream?workspaceId={victim_ws}",
        headers={
            settings.INTERNAL_MARKER_HEADER: settings.INTERNAL_MARKER_EXPECTED,
            "X-Workspace-Id": attested_ws,
        },
    )
    assert resp.status_code == 403


def test_sec02_sse_accepts_matching_org_header_and_workspace_query():
    """SEC-02: SSE org context with matching X-Workspace-Id + workspaceId returns attested X-Org-Id."""
    org_id = str(uuid4())
    ws_id = str(uuid4())
    req = _make_request(
        "/api/v1/ai/events/stream",
        headers={
            settings.INTERNAL_MARKER_HEADER: settings.INTERNAL_MARKER_EXPECTED,
            "X-Org-Id": org_id,
            "X-Workspace-Id": ws_id,
        },
        query=f"workspaceId={ws_id}",
    )
    assert get_tenant_org_id(req) == UUID(org_id)

