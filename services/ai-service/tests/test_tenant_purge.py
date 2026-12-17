import pytest
from uuid import uuid4
from unittest.mock import AsyncMock, MagicMock, patch
from fastapi.testclient import TestClient

from app.application.tenant_purge_service import AI_TENANT_TABLES_DELETE_ORDER, TenantPurgeService
from app.domain.models import CodeChunk
from app.infrastructure.persistence.in_memory_repositories import (
    InMemoryCodeChunkRepository,
    InMemoryGraphEdgeRepository,
)
from app.main import app


@pytest.mark.asyncio
async def test_sql_purge_deletes_all_tenant_tables_idempotently():
    org_id = uuid4()
    actor_id = uuid4()

    executed = []
    mock_conn = AsyncMock()
    mock_conn.fetchrow.side_effect = [None, {"organization_id": org_id}]

    async def fake_execute(sql, *args):
        executed.append((sql.strip(), args))
        if sql.strip().startswith("DELETE FROM code_chunks"):
            return "DELETE 7"
        return "DELETE 1"

    mock_conn.execute.side_effect = fake_execute
    mock_tx = MagicMock()
    mock_tx.__aenter__ = AsyncMock(return_value=None)
    mock_tx.__aexit__ = AsyncMock(return_value=None)
    mock_conn.transaction = MagicMock(return_value=mock_tx)

    mock_acquire = AsyncMock()
    mock_acquire.__aenter__.return_value = mock_conn
    mock_acquire.__aexit__.return_value = None
    mock_pool = MagicMock()
    mock_pool.acquire.return_value = mock_acquire

    service = TenantPurgeService(pool=mock_pool)
    first = await service.purge_organization(org_id, actor_user_id=actor_id, correlation_id="corr-1")
    assert first["alreadyPurged"] is False
    assert first["deletedRows"]["code_chunks"] == 7
    for table in AI_TENANT_TABLES_DELETE_ORDER:
        assert any(f"DELETE FROM {table} WHERE organization_id = $1" in sql for sql, _ in executed)
    assert any("INSERT INTO tenant_purge_log" in sql for sql, _ in executed)

    second = await service.purge_organization(org_id, actor_user_id=actor_id, correlation_id="corr-1")
    assert second["alreadyPurged"] is True
    assert second["deletedRows"] == {}


@pytest.mark.asyncio
async def test_in_memory_purge_preserves_other_tenants():
    org_a = uuid4()
    org_b = uuid4()
    repo_id = uuid4()
    chunk_repo = InMemoryCodeChunkRepository()
    await chunk_repo.save_chunk(CodeChunk(
        organization_id=org_a, repository_id=repo_id, commit_sha="a" * 40,
        file_path="A.java", symbol_name="A.run", content="x", content_hash="h1", embedding=[0.1, 0.2],
    ))
    await chunk_repo.save_chunk(CodeChunk(
        organization_id=org_b, repository_id=repo_id, commit_sha="b" * 40,
        file_path="B.java", symbol_name="B.run", content="y", content_hash="h2", embedding=[0.3, 0.4],
    ))

    service = TenantPurgeService()
    res = await service.purge_organization(org_a, in_memory_stores={"chunk_repo": chunk_repo})
    assert res["deletedRows"]["code_chunks"] == 1
    assert len(chunk_repo.chunks) == 1
    assert chunk_repo.chunks[0].organization_id == org_b


def test_internal_purge_endpoint_requires_attestation_and_delegates():
    org_id = uuid4()
    mock_conn = AsyncMock()
    mock_conn.fetchrow.return_value = None
    mock_conn.execute.return_value = "DELETE 0"
    mock_tx = MagicMock()
    mock_tx.__aenter__ = AsyncMock(return_value=None)
    mock_tx.__aexit__ = AsyncMock(return_value=None)
    mock_conn.transaction = MagicMock(return_value=mock_tx)
    mock_acquire = AsyncMock()
    mock_acquire.__aenter__.return_value = mock_conn
    mock_acquire.__aexit__.return_value = None
    mock_pool = MagicMock()
    mock_pool.acquire.return_value = mock_acquire

    client = TestClient(app)
    with patch("app.presentation.router.db_pool.get_pool", new=AsyncMock(return_value=mock_pool)):
        with patch("app.presentation.dependencies.settings.ENFORCE_INTERNAL_MARKER", True):
            with patch("app.presentation.dependencies.settings.INTERNAL_MARKER_EXPECTED", "test-secret"):
                denied = client.delete(f"/api/v1/ai/internal/purge/{org_id}")
                assert denied.status_code == 403

                allowed = client.delete(
                    f"/api/v1/ai/internal/purge/{org_id}",
                    headers={"X-ForgeAI-Internal": "test-secret"},
                )
                assert allowed.status_code == 200
                assert allowed.json()["organizationId"] == str(org_id)
                assert allowed.json()["alreadyPurged"] is False
