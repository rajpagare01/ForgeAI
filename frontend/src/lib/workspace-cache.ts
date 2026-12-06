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

type ScopeFilter = Partial<TenantCacheScope> & { resourcePrefixes?: string[] };

/**
 * Strictly tenant-, user-, workspace-, and project-scoped in-memory cache +
 * single-flight request deduplicator. Never shares entries across users,
 * organizations, workspaces, or projects, and guards writes with epoch/generation
 * tokens so stale in-flight fetches cannot overwrite newer refreshes or reappear
 * after invalidation/logout.
 */
class WorkspaceScopedCache {
  private entries = new Map<string, CacheEntry<unknown>>();
  private inflight = new Map<string, { promise: Promise<unknown>; scope: TenantCacheScope }>();
  private keyEpoch = new Map<string, number>();
  private latestGeneration = new Map<string, number>();
  private globalEpoch = 0;
  private generationCounter = 0;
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

  private matchesScopeFilter(scope: TenantCacheScope, key: string, filter: ScopeFilter): boolean {
    if (filter.userId !== undefined && (scope.userId ?? null) !== filter.userId) return false;
    if (filter.organizationId !== undefined && (scope.organizationId ?? null) !== filter.organizationId) return false;
    if (filter.workspaceId !== undefined && (scope.workspaceId ?? null) !== filter.workspaceId) return false;
    if (filter.projectId !== undefined && (scope.projectId ?? null) !== filter.projectId) return false;
    if (filter.resourcePrefixes && filter.resourcePrefixes.length > 0) {
      const resPart = key.split("|r=")[1] || "";
      if (!filter.resourcePrefixes.some((p) => resPart.startsWith(p))) return false;
    }
    return true;
  }

  private bumpKeyEpoch(key: string): number {
    const next = (this.keyEpoch.get(key) ?? 0) + 1;
    this.keyEpoch.set(key, next);
    return next;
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

    const existingInflight = this.inflight.get(key);
    if (existingInflight && !options.forceRefresh) {
      this.stats.deduped += 1;
      const data = (await existingInflight.promise) as T;
      return { data, fromCache: false, deduped: true };
    }

    if (options.forceRefresh) {
      this.entries.delete(key);
      this.bumpKeyEpoch(key);
    }

    const startGlobalEpoch = this.globalEpoch;
    const startKeyEpoch = this.keyEpoch.get(key) ?? 0;
    const requestGen = ++this.generationCounter;
    this.latestGeneration.set(key, requestGen);

    this.stats.misses += 1;
    const scopedCopy: TenantCacheScope = { ...scope };
    const promise = (async () => {
      const result = await fetcher();
      const stillValidEpoch =
        this.globalEpoch === startGlobalEpoch &&
        (this.keyEpoch.get(key) ?? 0) === startKeyEpoch &&
        this.latestGeneration.get(key) === requestGen;
      if (ttlMs > 0 && stillValidEpoch) {
        this.setCached(scopedCopy, resource, result, ttlMs, nowFn());
      }
      return result;
    })();

    const slot = { promise, scope: scopedCopy };
    this.inflight.set(key, slot);
    try {
      const data = await promise;
      return { data, fromCache: false, deduped: false };
    } finally {
      if (this.inflight.get(key) === slot) {
        this.inflight.delete(key);
      }
    }
  }

  public invalidateScope(filter: ScopeFilter): void {
    const keysToInvalidate = new Set<string>();
    for (const [key, entry] of this.entries.entries()) {
      if (this.matchesScopeFilter(entry.scope, key, filter)) {
        keysToInvalidate.add(key);
      }
    }
    for (const [key, slot] of this.inflight.entries()) {
      if (this.matchesScopeFilter(slot.scope, key, filter)) {
        keysToInvalidate.add(key);
      }
    }
    for (const key of keysToInvalidate) {
      this.bumpKeyEpoch(key);
      this.entries.delete(key);
      this.inflight.delete(key);
    }
  }

  public clearAll(): void {
    this.globalEpoch += 1;
    this.entries.clear();
    this.inflight.clear();
    this.keyEpoch.clear();
    this.latestGeneration.clear();
  }

  public getStats(): WorkspaceScopedCacheStats {
    return { ...this.stats };
  }

  public resetStats(): void {
    this.stats = { hits: 0, misses: 0, deduped: 0 };
  }
}

export const workspaceCache = new WorkspaceScopedCache();
