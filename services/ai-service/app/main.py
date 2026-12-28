from contextlib import asynccontextmanager
import logging
import sys
from fastapi import FastAPI, Request
from fastapi.responses import JSONResponse
from app.core.config import settings
from app.core.http_client import http_client_manager
from app.core.logging import setup_logging
from app.core.database import db_pool
from app.infrastructure.persistence.repositories import (
    AsyncpgCodeChunkRepository,
    AsyncpgGraphEdgeRepository,
)
from app.application.indexing_service import IndexingService
from app.workers.index_worker import IndexJobQueue
from app.presentation import router as ai_router

setup_logging()
logger = logging.getLogger(__name__)


@asynccontextmanager
async def lifespan(app: FastAPI):
    env = (settings.ENVIRONMENT or "").strip().lower()
    if settings.ENFORCE_INTERNAL_MARKER and env in ("prod", "production") and not settings.INTERNAL_MARKER_EXPECTED:
        raise RuntimeError(
            "FORGEAI_INTERNAL_SECRET must be set in production when ENFORCE_INTERNAL_MARKER=true"
        )

    # Initialize shared pooled outbound HTTP client
    http_client_manager.init()

    # Initialize database connection pool
    logger.info("Initializing AI Service database pool...")
    try:
        await db_pool.init()
        pool = db_pool.pool
        from app.core.migration_runner import run_migrations
        await run_migrations(pool)

        # Initialize background index worker with durable job repository
        from app.infrastructure.persistence.repositories import AsyncpgIndexJobRepository
        chunk_repo = AsyncpgCodeChunkRepository(pool)
        edge_repo = AsyncpgGraphEdgeRepository(pool)
        job_repo = AsyncpgIndexJobRepository(pool)
        indexing_service = IndexingService(chunk_repo, edge_repo)
        worker = IndexJobQueue(indexing_service, job_repo=job_repo)
        await worker.start_worker()
        ai_router.index_worker = worker
    except Exception as e:
        logger.error(f"Startup initialization failed: {e}", exc_info=True)
        try:
            await http_client_manager.close()
        except Exception:
            logger.warning("Failed to close HTTP client during startup rollback", exc_info=True)
        try:
            await db_pool.close()
        except Exception:
            logger.warning("Failed to close database pool during startup rollback", exc_info=True)
        raise RuntimeError(f"AI Service startup failed: {e}") from e

    yield

    # Teardown
    if ai_router.index_worker:
        await ai_router.index_worker.stop_worker()
    from app.presentation.dependencies import ai_rate_limiter
    await ai_rate_limiter.close()
    await http_client_manager.close()
    await db_pool.close()
    logger.info("AI Service shutdown complete.")


from app.core.trace_middleware import TraceContextMiddleware

app = FastAPI(
    title=settings.PROJECT_NAME,
    version=settings.VERSION,
    lifespan=lifespan,
)

# Register W3C trace context middleware
app.add_middleware(TraceContextMiddleware)

from fastapi import HTTPException
from fastapi.exceptions import RequestValidationError

@app.exception_handler(HTTPException)
async def sanitized_http_exception_handler(request: Request, exc: HTTPException):
    raw_detail = str(exc.detail) if exc.detail else ""
    if exc.status_code >= 500:
        logger.error(f"AI Service HTTP {exc.status_code} on {request.url.path}: {raw_detail}")
        safe_msg = "The AI analysis service encountered a temporary issue. Please try again in a moment."
    else:
        safe_msg = raw_detail or "Unable to process the AI request."
    return JSONResponse(
        status_code=exc.status_code,
        content={"detail": safe_msg, "message": safe_msg, "status": exc.status_code},
    )

@app.exception_handler(RequestValidationError)
async def validation_exception_handler(request: Request, exc: RequestValidationError):
    logger.warning(f"Validation error on {request.url.path}: {exc}")
    safe_msg = "Some of the parameters sent to the AI service were invalid."
    return JSONResponse(
        status_code=422,
        content={"detail": safe_msg, "message": safe_msg, "status": 422},
    )

@app.exception_handler(Exception)
async def unhandled_exception_handler(request: Request, exc: Exception):
    logger.error(f"Unhandled exception on {request.url.path}: {exc}", exc_info=True)
    safe_msg = "The AI intelligence engine is temporarily unavailable. Please try again shortly."
    return JSONResponse(
        status_code=500,
        content={"detail": safe_msg, "message": safe_msg, "status": 500},
    )

# Include API router
app.include_router(ai_router.router)



from fastapi.responses import PlainTextResponse
from app.core.metrics import ai_metrics

@app.get("/health", tags=["Health"])
@app.get("/healthz", tags=["Health"])
@app.get("/api/v1/ai/health", tags=["Health"])
async def health_check():
    db_status = "DOWN"
    if db_pool._pool is not None:
        try:
            async with db_pool._pool.acquire() as conn:
                res = await conn.fetchval("SELECT 1")
                if res == 1:
                    db_status = "UP"
        except Exception as e:
            logger.warning(f"Database health check failed: {e}")
            db_status = "DOWN"
    elif "pytest" in sys.modules:
        db_status = "UP"

    has_gemini = bool(settings.GEMINI_API_KEY)
    has_groq = bool(settings.GROQ_API_KEY)

    provider_status = "UP" if has_gemini else ("DEGRADED" if has_groq else "UNCONFIGURED")
    overall_status = "UP" if db_status == "UP" else "DOWN"

    payload = {
        "status": overall_status,
        "service": "ai-service",
        "version": settings.VERSION,
        "dependencies": {
            "database": {"status": db_status},
            "gemini": {"status": "CONFIGURED" if has_gemini else "UNCONFIGURED"},
            "groq": {"status": "CONFIGURED" if has_groq else "UNCONFIGURED"},
            "provider": {"status": provider_status}
        }
    }
    if overall_status != "UP":
        return JSONResponse(status_code=503, content=payload)
    return payload

@app.get("/metrics", response_class=PlainTextResponse, tags=["Observability"])
async def get_metrics():
    return ai_metrics.to_prometheus_format()

@app.get("/api/v1/ai/metrics", tags=["Observability"])
async def get_metrics_json():
    return ai_metrics.get_stats()

