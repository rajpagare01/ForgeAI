import json
import logging
from typing import Any, Dict, List, Optional
from uuid import UUID

logger = logging.getLogger(__name__)

# FK-safe deletion order for all tenant-scoped tables in ai_db.
AI_TENANT_TABLES_DELETE_ORDER: List[str] = [
    "dependency_evidence",
    "patch_proposals",
    "remediation_plans",
    "remediation_effectiveness",
    "action_events",
    "engineering_actions",
    "commit_analysis_reports",
    "generated_documents",
    "security_findings",
    "reliability_findings",
    "security_assessments",
    "reliability_assessments",
    "merge_evaluations",
    "test_recommendations",
    "test_validation_feedback",
    "distributed_impact_records",
    "repository_dependencies",
    "ai_indexing_jobs",
    "graph_edges",
    "analyses",
    "code_chunks",
]


class TenantPurgeService:
    """Idempotent GDPR organization erasure handler for ai-service (pgvector + intelligence state)."""

    def __init__(self, pool: Any = None, purged_log: Optional[set] = None):
        self.pool = pool
        self._in_memory_purged: set = purged_log if purged_log is not None else set()

    async def purge_organization(
        self,
        organization_id: UUID,
        actor_user_id: Optional[UUID] = None,
        correlation_id: Optional[str] = None,
        in_memory_stores: Optional[Dict[str, Any]] = None,
    ) -> Dict[str, Any]:
        if in_memory_stores is not None:
            return self._purge_in_memory(organization_id, in_memory_stores)

        if self.pool is None:
            return {
                "organizationId": str(organization_id),
                "alreadyPurged": False,
                "deletedRows": {},
            }

        async with self.pool.acquire() as conn:
            async with conn.transaction():
                already = await conn.fetchrow(
                    "SELECT organization_id FROM tenant_purge_log WHERE organization_id = $1;",
                    organization_id,
                )
                if already:
                    logger.info(
                        "[GDPR Purge] Organization %s already purged in ai-service (idempotent skip)",
                        organization_id,
                    )
                    return {
                        "organizationId": str(organization_id),
                        "alreadyPurged": True,
                        "deletedRows": {},
                    }

                deleted_rows: Dict[str, int] = {}
                for table in AI_TENANT_TABLES_DELETE_ORDER:
                    result = await conn.execute(
                        f"DELETE FROM {table} WHERE organization_id = $1;",
                        organization_id,
                    )
                    count = 0
                    if isinstance(result, str) and result.upper().startswith("DELETE "):
                        try:
                            count = int(result.split()[-1])
                        except Exception:
                            count = 0
                    deleted_rows[table] = count

                await conn.execute(
                    """
                    INSERT INTO tenant_purge_log (organization_id, actor_user_id, correlation_id, details_json)
                    VALUES ($1, $2, $3, $4::jsonb)
                    ON CONFLICT (organization_id) DO NOTHING;
                    """,
                    organization_id,
                    actor_user_id,
                    correlation_id,
                    json.dumps({"deletedRows": deleted_rows}),
                )

                logger.info(
                    "[GDPR Purge] Purged ai-service data for organization %s: %s",
                    organization_id,
                    deleted_rows,
                )
                return {
                    "organizationId": str(organization_id),
                    "alreadyPurged": False,
                    "deletedRows": deleted_rows,
                }

    def _purge_in_memory(self, organization_id: UUID, stores: Dict[str, Any]) -> Dict[str, Any]:
        if organization_id in self._in_memory_purged:
            return {
                "organizationId": str(organization_id),
                "alreadyPurged": True,
                "deletedRows": {},
            }
        deleted: Dict[str, int] = {}
        chunk_repo = stores.get("chunk_repo")
        if chunk_repo is not None and hasattr(chunk_repo, "chunks"):
            before = len(chunk_repo.chunks)
            chunk_repo.chunks = [c for c in chunk_repo.chunks if c.organization_id != organization_id]
            deleted["code_chunks"] = before - len(chunk_repo.chunks)
        edge_repo = stores.get("edge_repo")
        if edge_repo is not None and hasattr(edge_repo, "edges"):
            before = len(edge_repo.edges)
            edge_repo.edges = [e for e in edge_repo.edges if e.organization_id != organization_id]
            deleted["graph_edges"] = before - len(edge_repo.edges)
        analysis_repo = stores.get("analysis_repo")
        if analysis_repo is not None and hasattr(analysis_repo, "analyses"):
            before = len(analysis_repo.analyses)
            if isinstance(analysis_repo.analyses, dict):
                analysis_repo.analyses = {
                    k: v for k, v in analysis_repo.analyses.items()
                    if getattr(v, "organization_id", None) != organization_id
                }
            else:
                analysis_repo.analyses = [
                    v for v in analysis_repo.analyses
                    if getattr(v, "organization_id", None) != organization_id
                ]
            deleted["analyses"] = before - len(analysis_repo.analyses)
        doc_repo = stores.get("doc_repo")
        if doc_repo is not None and hasattr(doc_repo, "documents"):
            before = len(doc_repo.documents)
            if isinstance(doc_repo.documents, dict):
                doc_repo.documents = {
                    k: v for k, v in doc_repo.documents.items()
                    if getattr(v, "organization_id", None) != organization_id
                }
            else:
                doc_repo.documents = [
                    v for v in doc_repo.documents
                    if getattr(v, "organization_id", None) != organization_id
                ]
            deleted["generated_documents"] = before - len(doc_repo.documents)
        self._in_memory_purged.add(organization_id)
        return {
            "organizationId": str(organization_id),
            "alreadyPurged": False,
            "deletedRows": deleted,
        }
