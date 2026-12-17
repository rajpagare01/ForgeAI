from typing import Optional
import httpx

DEFAULT_LIMITS = httpx.Limits(max_connections=100, max_keepalive_connections=20)
DEFAULT_TIMEOUT = httpx.Timeout(15.0)


class HttpClientManager:
    """Shared pooled httpx.AsyncClient lifecycle manager for outbound HTTP I/O."""

    def __init__(self) -> None:
        self._client: Optional[httpx.AsyncClient] = None

    def init(self) -> httpx.AsyncClient:
        if self._client is None or self._client.is_closed:
            self._client = httpx.AsyncClient(
                limits=DEFAULT_LIMITS,
                timeout=DEFAULT_TIMEOUT,
            )
        return self._client

    def get_client(self) -> httpx.AsyncClient:
        if self._client is None or self._client.is_closed:
            return self.init()
        return self._client

    async def close(self) -> None:
        if self._client is not None and not self._client.is_closed:
            await self._client.aclose()
        self._client = None


http_client_manager = HttpClientManager()


def get_http_client() -> httpx.AsyncClient:
    return http_client_manager.get_client()
