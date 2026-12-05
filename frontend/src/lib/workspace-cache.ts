export interface TenantCacheScope {
  userId: string | null;
  organizationId: string | null;
  workspaceId: string | null;
  projectId?: string | null;
}

interface CacheEntry<T> {
  value: T;
  expiresAt: number;
  scope: TenantCacheScope;
}

export interface WorkspaceScopedCacheStats {
  hits: number;
  misses: number;
  deduped: number;
}

/**
 * Strictly tenant-, user-, workspace-, and project-scoped in-memory cache +
 * single-flight request deduplicator. Never shares entries across users,
 * organizations, workspaces, or projects, and clears stale state on mutations.
 */
class WorkspaceScopedCache {
  private entries = new Map<string, CacheEntry<unknown>>();
  private inflight = new Map<string, Promise<unknown>>();
  private stats: WorkspaceScopedCacheStats = { hits: 0, misses: 0, deduped: 0 };

  public buildKey(scope: TenantCacheScope, resource: string): string {
    return [
      `u=${scope.userId || "anon"}`,
      `o=${scope.organizationId || "none"}`,
      `w=${scope.workspaceId || "none"}`,
      `p=${scope.projectId || "none"}`,
      `r=${resource}`,
    ].join("|");
  }

  public getCached<T>(scope: TenantCacheScope, resource: string, now = Date.now()): T | undefined {
    const key = this.buildKey(scope, resource);
    const entry = this.entries.get(key);
    if (!entry) return undefined;
    if (entry.expiresAt <= now) {
      this.entries.delete(key);
      return undefined;
    }
    return entry.value as T;
  }

  public setCached<T>(scope: TenantCacheScope, resource: string, value: T, ttlMs: number, now = Date.now()): void {
    if (ttlMs <= 0) return;
    const key = this.buildKey(scope, resource);
    this.entries.set(key, {
      value,
      expiresAt: now + ttlMs,
      scope: { ...scope },
    });
  }

  public async getOrFetch<T>(
    scope: TenantCacheScope,
    resource: string,
    fetcher: () => Promise<T>,
    options: { ttlMs?: number; forceRefresh?: boolean; now?: () => number } = {}
  ): Promise<{ data: T; fromCache: boolean; deduped: boolean }> {
    const ttlMs = options.ttlMs ?? 0;
    const nowFn = options.now ?? Date.now;
    const key = this.buildKey(scope, resource);

    if (!options.forceRefresh && ttlMs > 0) {
      const hit = this.getCached<T>(scope, resource, nowFn());
      if (hit !== undefined) {
        this.stats.hits += 1;
        return { data: hit, fromCache: true, deduped: false };
      }
    }

    const existing = this.inflight.get(key);
    if (existing && !options.forceRefresh) {
      this.stats.deduped += 1;
      const data = (await existing) as T;
      return { data, fromCache: false, deduped: true };
    }

    this.stats.misses += 1;
    const promise = (async () => {
      const result = await fetcher();
      if (ttlMs > 0) {
        this.setCached(scope, resource, result, ttlMs, nowFn());
      }
      return result;
    })();

    this.inflight.set(key, promise);
    try {
      const data = await promise;
      return { data, fromCache: false, deduped: false };
    } finally {
      if (this.inflight.get(key) === promise) {
        this.inflight.delete(key);
      }
    }
  }

  public invalidateScope(
    filter: Partial<TenantCacheScope> & { resourcePrefixes?: string[] }
  ): void {
    const keysToDelete: string[] = [];
    for (const [key, entry] of this.entries.entries()) {
      if (filter.userId !== undefined && entry.scope.userId !== filter.userId) continue;
      if (filter.organizationId !== undefined && entry.scope.organizationId !== filter.organizationId) continue;
      if (filter.workspaceId !== undefined && entry.scope.workspaceId !== filter.workspaceId) continue;
      if (filter.projectId !== undefined && entry.scope.projectId !== filter.projectId) continue;
      if (filter.resourcePrefixes && filter.resourcePrefixes.length > 0) {
        const resPart = key.split("|r=")[1] || "";
        if (!filter.resourcePrefixes.some((p) => resPart.startsWith(p))) continue;
      }
      keysToDelete.push(key);
    }
    for (const k of keysToDelete) {
      this.entries.delete(k);
    }
    for (const key of this.inflight.keys()) {
      if (filter.workspaceId && !key.includes(`w=${filter.workspaceId || "none"}`)) continue;
      if (filter.projectId && !key.includes(`p=${filter.projectId || "none"}`)) continue;
      if (filter.resourcePrefixes && filter.resourcePrefixes.length > 0) {
        const resPart = key.split("|r=")[1] || "";
        if (!filter.resourcePrefixes.some((p) => resPart.startsWith(p))) continue;
      }
      this.inflight.delete(key);
    }
  }

  public clearAll(): void {
    this.entries.clear();
    this.inflight.clear();
  }

  public getStats(): WorkspaceScopedCacheStats {
    return { ...this.stats };
  }

  public resetStats(): void {
    this.stats = { hits: 0, misses: 0, deduped: 0 };
  }
}

export const workspaceCache = new WorkspaceScopedCache();
