/**
 * ForgeAI Enterprise Gateway API Client
 * Automatically handles JWT injection, Multi-Tenant X-Org-Id scoping,
 * W3C Trace Correlation headers, and automatic token refresh rotation.
 */

const GATEWAY_URL =
  process.env.NEXT_PUBLIC_GATEWAY_URL || "http://localhost:8080";

let fallbackHexCounter = 0;

function generateHex(length: number): string {
  const bytes = new Uint8Array(Math.ceil(length / 2));
  const cryptoObj =
    typeof globalThis !== "undefined" &&
      typeof globalThis.crypto?.getRandomValues === "function"
      ? globalThis.crypto
      : null;
  if (cryptoObj) {
    cryptoObj.getRandomValues(bytes);
    return Array.from(bytes)
      .map((b) => b.toString(16).padStart(2, "0"))
      .join("")
      .slice(0, length);
  }
  fallbackHexCounter = (fallbackHexCounter + 1) >>> 0;
  return fallbackHexCounter.toString(16).padStart(length, "0").slice(0, length);
}

function generateCorrelationId(): string {
  if (typeof globalThis !== "undefined" && globalThis.crypto?.randomUUID) {
    return globalThis.crypto.randomUUID().replace(/-/g, "");
  }
  return generateHex(32);
}

function generateTraceparent(): string {
  const traceId = generateHex(32);
  const spanId = generateHex(16);
  return `00-${traceId}-${spanId}-01`;
}

interface RequestOptions extends RequestInit {
  orgId?: string;
  skipAuth?: boolean;
  _retry?: boolean;
}

export interface ApiError extends Error {
  status?: number;
  statusText?: string;
  data?: any;
  details?: any;
  isNetworkError?: boolean;
}

export const TECHNICAL_ERROR_PATTERNS = [
  /Exception\b/i,
  /Traceback\b/i,
  /\bat\s+[a-zA-Z0-9_.$]+\(/,
  /\b(org\.springframework|java\.lang|java\.net|jakarta\.|io\.netty|reactor\.|com\.forgeai|psycopg|asyncpg|sqlalchemy|pydantic)\b/i,
  /\b(SQL|JDBC|Hibernate|constraint|violates check constraint|duplicate key value|null value in column|relation ".*" does not exist)\b/i,
  /\bHTTP Error \d+\b/i,
  /\bstatus code \d{3}\b/i,
  /\b[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\b/i,
  /\b(ECONNREFUSED|ETIMEDOUT|ENOTFOUND|Failed to fetch|NetworkError|AbortError|Load failed)\b/i,
];

export const STATUS_FALLBACK_MESSAGES: Record<number, string> = {
  400: "Some of the information provided wasn't valid. Please review your input and try again.",
  401: "Your session has expired. Please sign in again to continue.",
  403: "You don't have permission to perform this action in the current workspace.",
  404: "The requested item could not be found or is no longer available.",
  409: "This item already exists or conflicts with an existing record.",
  422: "We couldn't process your request. Please check your inputs and try again.",
  429: "Too many requests in a short period. Please wait a moment and try again.",
  500: "Something went wrong on our end. Please try again in a moment.",
  502: "An external service took too long to respond. Please try again shortly.",
  503: "This service is temporarily unavailable. Please try again in a few moments.",
  504: "The request timed out while waiting for a response. Please try again.",
};

export function sanitizeUserFacingError(
  status?: number,
  rawMessage?: string | null,
  fallback = "Something went wrong. Please try again."
): string {
  if (status && status >= 500) {
    return STATUS_FALLBACK_MESSAGES[status] || STATUS_FALLBACK_MESSAGES[500];
  }

  const trimmed = (rawMessage || "").trim();
  if (!trimmed) {
    return (status && STATUS_FALLBACK_MESSAGES[status]) || fallback;
  }

  const looksTechnical =
    trimmed.length > 220 ||
    trimmed.includes("\n") ||
    trimmed.startsWith("{") ||
    trimmed.startsWith("<") ||
    TECHNICAL_ERROR_PATTERNS.some((pattern) => pattern.test(trimmed));

  if (looksTechnical) {
    return (status && STATUS_FALLBACK_MESSAGES[status]) || fallback;
  }

  return trimmed;
}

export function formatUserError(
  err: unknown,
  fallback = "Unable to complete your request right now. Please try again."
): string {
  if (!err) return fallback;
  if (typeof err === "string") {
    return sanitizeUserFacingError(undefined, err, fallback);
  }
  if (typeof err === "object") {
    const anyErr = err as { status?: number; message?: string; detail?: string; error?: string };
    return sanitizeUserFacingError(
      anyErr.status,
      anyErr.message || anyErr.detail || anyErr.error,
      fallback
    );
  }
  return fallback;
}

class ApiClient {
  private baseUrl: string;
  private refreshPromise: Promise<string | null> | null = null;

  constructor(baseUrl: string) {
    this.baseUrl = baseUrl.replace(/\/$/, "");
  }

  private inMemoryAccessToken: string | null = null;

  public getAccessToken(): string | null {
    return this.inMemoryAccessToken;
  }

  public setAccessToken(token: string | null): void {
    this.inMemoryAccessToken = token || null;
    if (typeof window !== "undefined" && typeof localStorage !== "undefined") {
      try {
        localStorage.removeItem("forgeai_access_token");
        localStorage.removeItem("forgeai_refresh_token");
      } catch {
        // ignore storage restrictions
      }
    }
  }

  public getRefreshToken(): string | null {
    // Refresh tokens live exclusively in HttpOnly browser cookies managed via /api/auth/* BFF
    return null;
  }

  public setRefreshToken(_token: string | null): void {
    if (typeof window !== "undefined" && typeof localStorage !== "undefined") {
      try {
        localStorage.removeItem("forgeai_refresh_token");
      } catch {
        // ignore storage restrictions
      }
    }
  }

  public getActiveOrgId(): string | null {
    if (typeof window === "undefined") return null;
    return localStorage.getItem("forgeai_org_id");
  }

  public getCurrentUserId(): string | null {
    if (typeof window === "undefined") return null;
    try {
      const raw = localStorage.getItem("forgeai_user");
      if (!raw) return null;
      const parsed = JSON.parse(raw);
      return parsed?.id || null;
    } catch {
      return null;
    }
  }

  public setActiveOrgId(orgId: string | null): void {
    if (typeof window === "undefined") return;
    if (orgId) {
      localStorage.setItem("forgeai_org_id", orgId);
    } else {
      localStorage.removeItem("forgeai_org_id");
    }
  }

  public getActiveWorkspaceId(): string | null {
    if (typeof window === "undefined") return null;
    return localStorage.getItem("forgeai_workspace_id");
  }

  public setActiveWorkspaceId(workspaceId: string | null): void {
    if (typeof window === "undefined") return;
    if (workspaceId) {
      localStorage.setItem("forgeai_workspace_id", workspaceId);
    } else {
      localStorage.removeItem("forgeai_workspace_id");
    }
  }

  public getActiveWorkspaceType(): "PERSONAL" | "ORGANIZATION" {
    if (typeof window === "undefined") return "PERSONAL";
    const val = localStorage.getItem("forgeai_workspace_type");
    if (val === "ORGANIZATION") return "ORGANIZATION";
    if (val === "PERSONAL") return "PERSONAL";
    return localStorage.getItem("forgeai_org_id") ? "ORGANIZATION" : "PERSONAL";
  }

  public setActiveWorkspaceType(type: "PERSONAL" | "ORGANIZATION"): void {
    if (typeof window === "undefined") return;
    localStorage.setItem("forgeai_workspace_type", type);
  }


  public async tryRefreshToken(): Promise<string | null> {
    if (this.refreshPromise) {
      return this.refreshPromise;
    }

    const useBff = typeof window !== "undefined" && typeof document !== "undefined";
    const refreshToken = this.getRefreshToken();
    if (!useBff && !refreshToken) {
      this.clearTokensAndRedirect();
      return null;
    }

    this.refreshPromise = (async () => {
      try {
        const refreshUrl = useBff ? "/api/auth/refresh" : `${this.baseUrl}/api/v1/auth/refresh`;
        const response = await fetch(refreshUrl, {
          method: "POST",
          credentials: useBff ? "include" : "same-origin",
          headers: {
            "Content-Type": "application/json",
            "X-Correlation-Id": generateCorrelationId(),
            traceparent: generateTraceparent(),
          },
          body: JSON.stringify(useBff ? {} : { refreshToken }),
        });

        if (!response.ok) {
          if (response.status === 401 || response.status === 403) {
            console.warn(`[ApiClient] Refresh token rejected with HTTP ${response.status}`);
            this.clearTokensAndRedirect();
            return null;
          }
          console.warn(`[ApiClient] Transient token refresh error HTTP ${response.status}; keeping session intact.`);
          return null;
        }

        const data = await response.json();
        const newAccessToken = data.tokens?.accessToken || data.accessToken;
        const newRefreshToken = data.tokens?.refreshToken || data.refreshToken;

        if (newAccessToken) {
          this.setAccessToken(newAccessToken);
        }
        if (newRefreshToken) {
          this.setRefreshToken(newRefreshToken);
        }

        return newAccessToken || null;
      } catch (err) {
        console.warn("[ApiClient] Refresh token request failed (network/transient):", err);
        return null;
      } finally {
        this.refreshPromise = null;
      }
    })();

    return this.refreshPromise;
  }

  public clearTenantAndAnalysisCaches() {
    if (typeof window === "undefined") return;
    localStorage.removeItem("forgeai_org_id");
    localStorage.removeItem("forgeai_workspace_id");
    localStorage.removeItem("forgeai_workspace_type");
    localStorage.removeItem("forgeai_selected_repo_id");
    localStorage.removeItem("forgeai_last_analysis_global");
    for (const key of Object.keys(localStorage)) {
      if (key.startsWith("forgeai_last_analysis_") || key.startsWith("forgeai_selected_branch_")) {
        localStorage.removeItem(key);
      }
    }
  }

  private clearTokensAndRedirect() {
    this.setAccessToken(null);
    this.setRefreshToken(null);
    this.clearTenantAndAnalysisCaches();
    if (typeof window !== "undefined") {
      localStorage.removeItem("forgeai_user");
      const pathname = window.location.pathname;
      if (pathname.startsWith("/login") || pathname.startsWith("/auth/github/callback")) {
        return;
      }
      const returnTo = `${pathname}${window.location.search || ""}`;
      window.location.href = `/login?expired=true&redirect=${encodeURIComponent(
        returnTo
      )}`;
    }
  }

  public async requestRaw(
    endpoint: string,
    options: RequestOptions = {}
  ): Promise<Response> {
    const url = endpoint.startsWith("http")
      ? endpoint
      : `${this.baseUrl}${endpoint.startsWith("/") ? "" : "/"}${endpoint}`;

    const headers = this.prepareRequestHeaders(endpoint, options);

    let response: Response;
    try {
      response = await fetch(url, { ...options, headers });
    } catch (networkError: any) {
      if (process.env.NODE_ENV !== "production") {
        console.warn(`Gateway fetch failed for ${url}:`, networkError);
      }
      const netErr: ApiError = new Error(networkError?.message || "Unable to reach the ForgeAI server. Please check your connection and try again.") as ApiError;
      netErr.status = 0;
      netErr.isNetworkError = true;
      throw netErr;
    }

    if (response.status === 401 && !options.skipAuth && !options._retry) {
      const newToken = await this.tryRefreshToken();
      if (newToken) {
        headers.set("Authorization", `Bearer ${newToken}`);
        return this.requestRaw(endpoint, { ...options, headers, _retry: true });
      }
      const sessionErr: ApiError = new Error("Session expired. Please log in again.") as ApiError;
      sessionErr.status = 401;
      throw sessionErr;
    }

    if (!response.ok) {
      let errorData: any = null;
      try {
        errorData = await response.json();
      } catch {
        // fallback to statusText
      }
      if (process.env.NODE_ENV !== "production" && errorData) {
        console.warn(`[ApiClient] Request to ${endpoint} failed (${response.status}):`, errorData);
      }
      const rawErrorMessage =
        errorData?.detail || errorData?.message || errorData?.error || response.statusText || "";
      const safeMessage = sanitizeUserFacingError(
        response.status,
        typeof rawErrorMessage === "string" ? rawErrorMessage : ""
      );
      const apiError: ApiError = new Error(safeMessage) as ApiError;
      apiError.status = response.status;
      apiError.statusText = response.statusText;
      apiError.data = errorData;
      apiError.details = errorData;
      throw apiError;
    }

    return response;
  }

  private prepareRequestHeaders(endpoint: string, options: RequestOptions = {}): Headers {
    const headers = new Headers(options.headers || {});

    if (!headers.has("Content-Type") && options.body && typeof options.body === "string") {
      headers.set("Content-Type", "application/json");
    }
    if (!headers.has("X-Correlation-Id")) {
      headers.set("X-Correlation-Id", generateCorrelationId());
    }
    if (!headers.has("traceparent")) {
      headers.set("traceparent", generateTraceparent());
    }

    let path = endpoint;
    if (endpoint.startsWith("http")) {
      try {
        path = new URL(endpoint).pathname;
      } catch {
        path = endpoint;
      }
    }
    const isUserScopedEndpoint =
      path.startsWith("/api/v1/organizations") ||
      path.startsWith("/api/v1/workspaces") ||
      path.startsWith("/api/v1/auth") ||
      path.startsWith("/api/v1/users") ||
      path.startsWith("/.well-known") ||
      path.startsWith("/actuator");

    if (!isUserScopedEndpoint) {
      const workspaceType = this.getActiveWorkspaceType();
      const orgId = options.orgId || (workspaceType === "ORGANIZATION" ? this.getActiveOrgId() : null);
      const isValidUuid =
        typeof orgId === "string" &&
        /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(orgId);
      if (isValidUuid && !headers.has("X-Org-Id")) {
        headers.set("X-Org-Id", orgId as string);
        if (!headers.has("X-Workspace-Scope")) {
          headers.set("X-Workspace-Scope", "ORGANIZATION");
        }
      } else {
        const wsId = this.getActiveWorkspaceId();
        if (wsId && !headers.has("X-Workspace-Id")) {
          const isValidWsUuid =
            typeof wsId === "string" &&
            /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(wsId);
          if (isValidWsUuid) {
            headers.set("X-Workspace-Id", wsId);
            headers.set("X-Workspace-Scope", workspaceType);
          }
        }
      }
    }

    if (!options.skipAuth) {
      const token = this.getAccessToken();
      if (token && !headers.has("Authorization")) {
        headers.set("Authorization", `Bearer ${token}`);
      }
    }
    return headers;
  }

  public getStreamHeaders(endpoint: string): Headers {
    return this.prepareRequestHeaders(endpoint, {});
  }

  public async request<T = unknown>(
    endpoint: string,
    options: RequestOptions = {}
  ): Promise<T> {
    const response = await this.requestRaw(endpoint, options);

    // Check for empty body / 204
    if (response.status === 204) {
      return {} as T;
    }

    const contentType = response.headers.get("content-type");
    if (contentType && contentType.includes("application/json")) {
      return (await response.json()) as T;
    }

    return (await response.text()) as unknown as T;
  }

  public get<T = unknown>(endpoint: string, options: RequestOptions = {}): Promise<T> {
    return this.request<T>(endpoint, { ...options, method: "GET" });
  }

  public post<T = unknown>(
    endpoint: string,
    data?: unknown,
    options: RequestOptions = {}
  ): Promise<T> {
    return this.request<T>(endpoint, {
      ...options,
      method: "POST",
      body: typeof data === "string" ? data : (data ? JSON.stringify(data) : undefined),
    });
  }

  public put<T = unknown>(
    endpoint: string,
    data?: unknown,
    options: RequestOptions = {}
  ): Promise<T> {
    return this.request<T>(endpoint, {
      ...options,
      method: "PUT",
      body: typeof data === "string" ? data : (data ? JSON.stringify(data) : undefined),
    });
  }

  public patch<T = unknown>(
    endpoint: string,
    data?: unknown,
    options: RequestOptions = {}
  ): Promise<T> {
    return this.request<T>(endpoint, {
      ...options,
      method: "PATCH",
      body: typeof data === "string" ? data : (data ? JSON.stringify(data) : undefined),
    });
  }

  public delete<T = unknown>(endpoint: string, options: RequestOptions = {}): Promise<T> {
    return this.request<T>(endpoint, { ...options, method: "DELETE" });
  }

  // Unified Traceability & Project Intelligence
  public getProjectTraceability<T = unknown>(projectId: string): Promise<T> {
    return this.get<T>(`/api/v1/projects/${projectId}/traceability`);
  }

  public getProjectHealth<T = unknown>(projectId: string): Promise<T> {
    return this.get<T>(`/api/v1/projects/${projectId}/traceability/health`);
  }

  public getProjectGaps<T = unknown>(projectId: string): Promise<T> {
    return this.get<T>(`/api/v1/projects/${projectId}/traceability/gaps`);
  }

  public syncTraceability<T = unknown>(projectId: string): Promise<T> {
    return this.post<T>(`/api/v1/projects/${projectId}/traceability/sync`);
  }

  public createTraceabilityLink<T = unknown>(projectId: string, link: unknown): Promise<T> {
    return this.post<T>(`/api/v1/projects/${projectId}/traceability/links`, link);
  }

  public deleteTraceabilityLink<T = unknown>(projectId: string, linkId: string): Promise<T> {
    return this.delete<T>(`/api/v1/projects/${projectId}/traceability/links/${linkId}`);
  }

  public listProjectRepositories<T = unknown>(projectId: string): Promise<T> {
    return this.get<T>(`/api/v1/projects/${projectId}/repositories`);
  }

  public linkProjectRepository<T = unknown>(
    projectId: string,
    repositoryId: string,
    repositoryName?: string,
    options: RequestOptions = {}
  ): Promise<T> {
    return this.post<T>(`/api/v1/projects/${projectId}/repositories`, { repositoryId, repositoryName }, options);
  }

  public unlinkProjectRepository<T = unknown>(projectId: string, repositoryId: string): Promise<T> {
    return this.delete<T>(`/api/v1/projects/${projectId}/repositories/${repositoryId}`);
  }

  public createTraceabilitySnapshot<T = unknown>(projectId: string, snapshot: unknown): Promise<T> {
    return this.post<T>(`/api/v1/projects/${projectId}/traceability/snapshots`, snapshot);
  }

  public listTraceabilitySnapshots<T = unknown>(projectId: string): Promise<T> {
    return this.get<T>(`/api/v1/projects/${projectId}/traceability/snapshots`);
  }

  public getTraceabilitySnapshot<T = unknown>(projectId: string, snapshotId: string): Promise<T> {
    return this.get<T>(`/api/v1/projects/${projectId}/traceability/snapshots/${snapshotId}`);
  }

  public getRequirementTraceability<T = unknown>(requirementId: string): Promise<T> {
    return this.get<T>(`/api/v1/requirements/${requirementId}/traceability`);
  }

  public getTaskTraceability<T = unknown>(taskId: string): Promise<T> {
    return this.get<T>(`/api/v1/tasks/${taskId}/traceability`);
  }

  public listOrganizationTeams<T = unknown>(organizationId: string): Promise<T> {
    return this.get<T>(`/api/v1/organizations/${organizationId}/teams`);
  }

  public listOrganizationRoles<T = unknown>(organizationId: string): Promise<T> {
    return this.get<T>(`/api/v1/organizations/${organizationId}/roles`);
  }

  public updateProject<T = unknown>(projectId: string, data: unknown): Promise<T> {
    return this.patch<T>(`/api/v1/projects/${projectId}`, data);
  }

  public deleteProject<T = unknown>(projectId: string): Promise<T> {
    return this.delete<T>(`/api/v1/projects/${projectId}`);
  }

  public updateRequirement<T = unknown>(requirementId: string, data: unknown): Promise<T> {
    return this.patch<T>(`/api/v1/requirements/${requirementId}`, data);
  }

  public deleteRequirement<T = unknown>(requirementId: string): Promise<T> {
    return this.delete<T>(`/api/v1/requirements/${requirementId}`);
  }

  public async searchProjectTasks<T = unknown>(
    projectId: string,
    queryString = ""
  ): Promise<{ items: T[]; totalCount: number; page: number; size: number; totalPages: number }> {
    const suffix = queryString ? `?${queryString}` : "";
    const response = await this.requestRaw(`/api/v1/projects/${projectId}/tasks${suffix}`, { method: "GET" });
    const items = (await response.json()) as T[];
    return {
      items: Array.isArray(items) ? items : [],
      totalCount: Number(response.headers.get("X-Total-Count") || items.length || 0),
      page: Number(response.headers.get("X-Page") || 0),
      size: Number(response.headers.get("X-Page-Size") || items.length || 0),
      totalPages: Number(response.headers.get("X-Total-Pages") || (items.length ? 1 : 0)),
    };
  }

  public updateTask<T = unknown>(taskId: string, data: unknown): Promise<T> {
    return this.patch<T>(`/api/v1/tasks/${taskId}`, data);
  }

  public deleteTask<T = unknown>(taskId: string): Promise<T> {
    return this.delete<T>(`/api/v1/tasks/${taskId}`);
  }

  public reorderTask<T = unknown>(taskId: string, data: unknown, strictWip = false): Promise<T> {
    const suffix = strictWip ? "?strictWip=true" : "";
    return this.patch<T>(`/api/v1/tasks/${taskId}/reorder${suffix}`, data);
  }

  public bulkUpdateTasks<T = unknown>(projectId: string, data: unknown): Promise<T> {
    return this.post<T>(`/api/v1/projects/${projectId}/tasks/bulk`, data);
  }

  public listProjectLabels<T = unknown>(projectId: string): Promise<T> {
    return this.get<T>(`/api/v1/projects/${projectId}/labels`);
  }

  public createProjectLabel<T = unknown>(projectId: string, data: { name: string; color?: string }): Promise<T> {
    return this.post<T>(`/api/v1/projects/${projectId}/labels`, data);
  }

  public deleteProjectLabel<T = unknown>(projectId: string, labelId: string): Promise<T> {
    return this.delete<T>(`/api/v1/projects/${projectId}/labels/${labelId}`);
  }

  public listSprints<T = unknown>(projectId: string): Promise<T> {
    return this.get<T>(`/api/v1/projects/${projectId}/sprints`);
  }

  public createSprint<T = unknown>(projectId: string, data: unknown): Promise<T> {
    return this.post<T>(`/api/v1/projects/${projectId}/sprints`, data);
  }

  public startSprint<T = unknown>(sprintId: string): Promise<T> {
    return this.post<T>(`/api/v1/sprints/${sprintId}/start`, {});
  }

  public completeSprint<T = unknown>(sprintId: string, nextSprintId?: string | null): Promise<T> {
    return this.post<T>(`/api/v1/sprints/${sprintId}/complete`, nextSprintId ? { nextSprintId } : {});
  }

  public listMilestones<T = unknown>(projectId: string): Promise<T> {
    return this.get<T>(`/api/v1/projects/${projectId}/milestones`);
  }

  public createMilestone<T = unknown>(projectId: string, data: unknown): Promise<T> {
    return this.post<T>(`/api/v1/projects/${projectId}/milestones`, data);
  }

  public updateMilestone<T = unknown>(milestoneId: string, data: unknown): Promise<T> {
    return this.patch<T>(`/api/v1/milestones/${milestoneId}`, data);
  }

  public listTaskDependencies<T = unknown>(taskId: string): Promise<T> {
    return this.get<T>(`/api/v1/tasks/${taskId}/dependencies`);
  }

  public addTaskDependency<T = unknown>(taskId: string, targetTaskId: string, dependencyType: string): Promise<T> {
    return this.post<T>(`/api/v1/tasks/${taskId}/dependencies`, { targetTaskId, dependencyType });
  }

  public deleteTaskDependency<T = unknown>(taskId: string, dependencyId: string): Promise<T> {
    return this.delete<T>(`/api/v1/tasks/${taskId}/dependencies/${dependencyId}`);
  }

  public listTaskComments<T = unknown>(taskId: string): Promise<T> {
    return this.get<T>(`/api/v1/tasks/${taskId}/comments`);
  }

  public addTaskComment<T = unknown>(taskId: string, body: string): Promise<T> {
    return this.post<T>(`/api/v1/tasks/${taskId}/comments`, { body });
  }

  public updateTaskComment<T = unknown>(taskId: string, commentId: string, body: string): Promise<T> {
    return this.patch<T>(`/api/v1/tasks/${taskId}/comments/${commentId}`, { body });
  }

  public deleteTaskComment<T = unknown>(taskId: string, commentId: string): Promise<T> {
    return this.delete<T>(`/api/v1/tasks/${taskId}/comments/${commentId}`);
  }

  public listTaskWatchers<T = unknown>(taskId: string): Promise<T> {
    return this.get<T>(`/api/v1/tasks/${taskId}/watchers`);
  }

  public addTaskWatcher<T = unknown>(taskId: string, userId?: string): Promise<T> {
    return this.post<T>(`/api/v1/tasks/${taskId}/watchers`, userId ? { userId } : {});
  }

  public removeSelfTaskWatcher<T = unknown>(taskId: string): Promise<T> {
    return this.delete<T>(`/api/v1/tasks/${taskId}/watchers/me`);
  }

  public listTaskActivity<T = unknown>(taskId: string): Promise<T> {
    return this.get<T>(`/api/v1/tasks/${taskId}/activity`);
  }

  public listTaskAttachments<T = unknown>(taskId: string): Promise<T> {
    return this.get<T>(`/api/v1/tasks/${taskId}/attachments`);
  }

  public async uploadTaskAttachment<T = unknown>(taskId: string, file: File): Promise<T> {
    const formData = new FormData();
    formData.append("file", file);
    const res = await this.requestRaw(`/api/v1/tasks/${taskId}/attachments`, {
      method: "POST",
      body: formData,
    });
    return (await res.json()) as T;
  }

  public async downloadTaskAttachment(taskId: string, attachmentId: string): Promise<Blob> {
    const res = await this.requestRaw(`/api/v1/tasks/${taskId}/attachments/${attachmentId}/download`, {
      method: "GET",
    });
    return res.blob();
  }

  public deleteTaskAttachment<T = unknown>(taskId: string, attachmentId: string): Promise<T> {
    return this.delete<T>(`/api/v1/tasks/${taskId}/attachments/${attachmentId}`);
  }

  public getProjectWorkflow<T = unknown>(projectId: string): Promise<T> {
    return this.get<T>(`/api/v1/projects/${projectId}/workflow`);
  }

  public updateProjectWorkflow<T = unknown>(projectId: string, columns: unknown[]): Promise<T> {
    return this.put<T>(`/api/v1/projects/${projectId}/workflow`, { columns });
  }

  public getProjectAnalytics<T = unknown>(projectId: string): Promise<T> {
    return this.get<T>(`/api/v1/projects/${projectId}/analytics`);
  }

  public async exportProjectTasks(
    projectId: string,
    format: "csv" | "json",
    queryString = ""
  ): Promise<Blob> {
    const params = new URLSearchParams(queryString);
    params.set("format", format);
    const res = await this.requestRaw(`/api/v1/projects/${projectId}/tasks/export?${params.toString()}`, {
      method: "GET",
    });
    return res.blob();
  }

  // Enterprise Testing & QA Management
  public listTestSuites<T = unknown>(params?: {
    repositoryId?: string;
    executionType?: string;
    q?: string;
  }): Promise<T> {
    const qs = new URLSearchParams();
    if (params?.repositoryId) qs.set("repositoryId", params.repositoryId);
    if (params?.executionType) qs.set("executionType", params.executionType);
    if (params?.q) qs.set("q", params.q);
    const query = qs.toString();
    return this.get<T>(`/api/v1/test-suites${query ? `?${query}` : ""}`);
  }

  public createTestSuite<T = unknown>(payload: unknown): Promise<T> {
    return this.post<T>("/api/v1/test-suites", payload);
  }

  public updateTestSuite<T = unknown>(suiteId: string, payload: unknown): Promise<T> {
    return this.patch<T>(`/api/v1/test-suites/${suiteId}`, payload);
  }

  public deleteTestSuite<T = unknown>(suiteId: string): Promise<T> {
    return this.delete<T>(`/api/v1/test-suites/${suiteId}`);
  }

  public listTestCases<T = unknown>(params?: {
    suiteId?: string;
    requirementKey?: string;
    priority?: string;
    executionType?: string;
    q?: string;
  }): Promise<T> {
    const qs = new URLSearchParams();
    if (params?.suiteId) qs.set("suiteId", params.suiteId);
    if (params?.requirementKey) qs.set("requirementKey", params.requirementKey);
    if (params?.priority) qs.set("priority", params.priority);
    if (params?.executionType) qs.set("executionType", params.executionType);
    if (params?.q) qs.set("q", params.q);
    const query = qs.toString();
    return this.get<T>(`/api/v1/test-cases${query ? `?${query}` : ""}`);
  }

  public createTestCase<T = unknown>(payload: unknown): Promise<T> {
    return this.post<T>("/api/v1/test-cases", payload);
  }

  public updateTestCase<T = unknown>(caseId: string, payload: unknown): Promise<T> {
    return this.patch<T>(`/api/v1/test-cases/${caseId}`, payload);
  }

  public deleteTestCase<T = unknown>(caseId: string): Promise<T> {
    return this.delete<T>(`/api/v1/test-cases/${caseId}`);
  }

  public listTestPlans<T = unknown>(params?: { projectId?: string; status?: string }): Promise<T> {
    const qs = new URLSearchParams();
    if (params?.projectId) qs.set("projectId", params.projectId);
    if (params?.status) qs.set("status", params.status);
    const query = qs.toString();
    return this.get<T>(`/api/v1/test-plans${query ? `?${query}` : ""}`);
  }

  public createTestPlan<T = unknown>(payload: unknown): Promise<T> {
    return this.post<T>("/api/v1/test-plans", payload);
  }

  public updateTestPlan<T = unknown>(planId: string, payload: unknown): Promise<T> {
    return this.patch<T>(`/api/v1/test-plans/${planId}`, payload);
  }

  public deleteTestPlan<T = unknown>(planId: string): Promise<T> {
    return this.delete<T>(`/api/v1/test-plans/${planId}`);
  }

  public launchTestPlanRun<T = unknown>(planId: string, payload: unknown = {}): Promise<T> {
    return this.post<T>(`/api/v1/test-plans/${planId}/runs`, payload);
  }

  public recordManualTestResults<T = unknown>(runId: string, payload: unknown): Promise<T> {
    return this.post<T>(`/api/v1/test-runs/${runId}/manual-results`, payload);
  }

  public async getTestResultsFiltered<T = unknown>(
    runId: string,
    params?: {
      status?: string;
      suiteId?: string;
      q?: string;
      flakyOnly?: boolean;
      page?: number;
      size?: number;
      sortBy?: string;
      sortDir?: string;
    }
  ): Promise<{ items: T[]; totalCount: number; page: number; size: number; totalPages: number }> {
    const qs = new URLSearchParams();
    if (params?.status) qs.set("status", params.status);
    if (params?.suiteId) qs.set("suiteId", params.suiteId);
    if (params?.q) qs.set("q", params.q);
    if (params?.flakyOnly) qs.set("flakyOnly", "true");
    if (params?.page !== undefined) qs.set("page", String(params.page));
    if (params?.size !== undefined) qs.set("size", String(params.size));
    if (params?.sortBy) qs.set("sortBy", params.sortBy);
    if (params?.sortDir) qs.set("sortDir", params.sortDir);
    const query = qs.toString();
    const res = await this.requestRaw(
      `/api/v1/test-runs/${runId}/results${query ? `?${query}` : ""}`,
      { method: "GET" }
    );
    const items = (await res.json()) as T[];
    return {
      items: Array.isArray(items) ? items : [],
      totalCount: Number(res.headers.get("X-Total-Count") ?? (Array.isArray(items) ? items.length : 0)),
      page: Number(res.headers.get("X-Page") ?? 0),
      size: Number(res.headers.get("X-Page-Size") ?? (Array.isArray(items) ? items.length : 0)),
      totalPages: Number(res.headers.get("X-Total-Pages") ?? 1),
    };
  }

  public async uploadFormattedTestReport<T = unknown>(
    runId: string,
    format: string,
    payload: string | File
  ): Promise<T> {
    const qs = `?format=${encodeURIComponent(format)}`;
    if (typeof payload === "string") {
      const isXml = format.endsWith("_XML");
      const res = await this.requestRaw(`/api/v1/test-runs/${runId}/reports${qs}`, {
        method: "POST",
        headers: {
          "Content-Type": isXml ? "application/xml" : "application/json",
        },
        body: payload,
      });
      return (await res.json()) as T;
    }
    const formData = new FormData();
    formData.append("file", payload);
    const res = await this.requestRaw(`/api/v1/test-runs/${runId}/reports${qs}`, {
      method: "POST",
      body: formData,
    });
    return (await res.json()) as T;
  }

  public async uploadCoverageReport<T = unknown>(
    runId: string,
    format: string,
    payload: string | File,
    branch?: string
  ): Promise<T> {
    const qs = new URLSearchParams({ format });
    if (branch) qs.set("branch", branch);
    if (typeof payload === "string") {
      const contentType = format === "LCOV" ? "text/plain" : "application/xml";
      const res = await this.requestRaw(`/api/v1/test-runs/${runId}/coverage?${qs.toString()}`, {
        method: "POST",
        headers: { "Content-Type": contentType },
        body: payload,
      });
      return (await res.json()) as T;
    }
    const formData = new FormData();
    formData.append("file", payload);
    const res = await this.requestRaw(`/api/v1/test-runs/${runId}/coverage?${qs.toString()}`, {
      method: "POST",
      body: formData,
    });
    return (await res.json()) as T;
  }

  public getRunCoverage<T = unknown>(runId: string): Promise<T> {
    return this.get<T>(`/api/v1/test-runs/${runId}/coverage`);
  }

  public getCoverageTrends<T = unknown>(repositoryId?: string): Promise<T> {
    const qs = repositoryId ? `?repositoryId=${encodeURIComponent(repositoryId)}` : "";
    return this.get<T>(`/api/v1/testing/coverage/trends${qs}`);
  }

  public listQualityGates<T = unknown>(projectId?: string): Promise<T> {
    const qs = projectId ? `?projectId=${encodeURIComponent(projectId)}` : "";
    return this.get<T>(`/api/v1/testing/quality-gates${qs}`);
  }

  public createQualityGate<T = unknown>(payload: unknown): Promise<T> {
    return this.post<T>("/api/v1/testing/quality-gates", payload);
  }

  public updateQualityGate<T = unknown>(gateId: string, payload: unknown): Promise<T> {
    return this.put<T>(`/api/v1/testing/quality-gates/${gateId}`, payload);
  }

  public evaluateRunQualityGate<T = unknown>(
    runId: string,
    params?: { policyId?: string; baselineRunId?: string }
  ): Promise<T> {
    const qs = new URLSearchParams();
    if (params?.policyId) qs.set("policyId", params.policyId);
    if (params?.baselineRunId) qs.set("baselineRunId", params.baselineRunId);
    const query = qs.toString();
    return this.get<T>(`/api/v1/test-runs/${runId}/quality-gate${query ? `?${query}` : ""}`);
  }

  public listFlakyTests<T = unknown>(params?: { repositoryId?: string; includeQuarantined?: boolean }): Promise<T> {
    const qs = new URLSearchParams();
    if (params?.repositoryId) qs.set("repositoryId", params.repositoryId);
    if (params?.includeQuarantined !== undefined) {
      qs.set("includeQuarantined", String(params.includeQuarantined));
    }
    const query = qs.toString();
    return this.get<T>(`/api/v1/testing/flaky-tests${query ? `?${query}` : ""}`);
  }

  public quarantineTestCase<T = unknown>(caseId: string, reason?: string): Promise<T> {
    return this.post<T>(`/api/v1/test-cases/${caseId}/quarantine`, { reason: reason || "" });
  }

  public unquarantineTestCase<T = unknown>(caseId: string): Promise<T> {
    return this.delete<T>(`/api/v1/test-cases/${caseId}/quarantine`);
  }

  public compareTestRuns<T = unknown>(runId: string, baselineRunId: string): Promise<T> {
    return this.get<T>(
      `/api/v1/test-runs/${runId}/compare?baselineRunId=${encodeURIComponent(baselineRunId)}`
    );
  }

  public listTestResultArtifacts<T = unknown>(runId: string, resultId: string): Promise<T> {
    return this.get<T>(`/api/v1/test-runs/${runId}/results/${resultId}/artifacts`);
  }

  public async uploadTestResultArtifact<T = unknown>(
    runId: string,
    resultId: string,
    file: File,
    artifactType?: string
  ): Promise<T> {
    const formData = new FormData();
    formData.append("file", file);
    const qs = artifactType ? `?artifactType=${encodeURIComponent(artifactType)}` : "";
    const res = await this.requestRaw(
      `/api/v1/test-runs/${runId}/results/${resultId}/artifacts${qs}`,
      { method: "POST", body: formData }
    );
    return (await res.json()) as T;
  }

  public async downloadTestResultArtifact(artifactId: string): Promise<Blob> {
    const res = await this.requestRaw(`/api/v1/testing/artifacts/${artifactId}/download`, {
      method: "GET",
    });
    return res.blob();
  }

  public deleteTestResultArtifact<T = unknown>(artifactId: string): Promise<T> {
    return this.delete<T>(`/api/v1/testing/artifacts/${artifactId}`);
  }

  public getTestingAnalyticsTrends<T = unknown>(params?: {
    repositoryId?: string;
    days?: number;
  }): Promise<T> {
    const qs = new URLSearchParams();
    if (params?.repositoryId) qs.set("repositoryId", params.repositoryId);
    if (params?.days !== undefined) qs.set("days", String(params.days));
    const query = qs.toString();
    return this.get<T>(`/api/v1/testing/analytics/trends${query ? `?${query}` : ""}`);
  }

  public getTestingDurationRegressions<T = unknown>(repositoryId?: string): Promise<T> {
    const qs = repositoryId ? `?repositoryId=${encodeURIComponent(repositoryId)}` : "";
    return this.get<T>(`/api/v1/testing/analytics/duration-regressions${qs}`);
  }

  public dispatchTestTrigger<T = unknown>(payload: unknown): Promise<T> {
    return this.post<T>("/api/v1/testing/triggers/dispatch", payload);
  }

  public getTestingRetentionPolicy<T = unknown>(): Promise<T> {
    return this.get<T>("/api/v1/testing/retention-policy");
  }

  public updateTestingRetentionPolicy<T = unknown>(payload: {
    retainDays?: number;
    retainArtifactsDays?: number;
  }): Promise<T> {
    return this.put<T>("/api/v1/testing/retention-policy", payload);
  }

  public ingestTestResultsBatch<T = unknown>(runId: string, payload: { results: unknown[] }): Promise<T> {
    return this.post<T>(`/api/v1/test-runs/${runId}/results/batch`, payload);
  }

  public getRequirementTests<T = unknown>(reqKey: string): Promise<T> {
    return this.get<T>(`/api/v1/traceability/requirements/${encodeURIComponent(reqKey)}/tests`);
  }

  // IAM: Workspaces, Organization Members, Invitations, Teams, Roles & User Profile
  public getMyPersonalWorkspace<T = unknown>(): Promise<T> {
    return this.get<T>("/api/v1/workspaces/me/personal");
  }

  public resolveOrganizationWorkspace<T = unknown>(organizationId: string): Promise<T> {
    return this.post<T>(`/api/v1/workspaces/organization/${organizationId}`);
  }

  public getGitHubAuthConfig<T = unknown>(): Promise<T> {
    return this.get<T>("/api/v1/auth/github/config", { skipAuth: true });
  }

  public listOrganizationMembers<T = unknown>(organizationId: string): Promise<T> {
    return this.get<T>(`/api/v1/organizations/${organizationId}/members`);
  }

  public getMyOrganizationMembership<T = unknown>(organizationId: string): Promise<T> {
    return this.get<T>(`/api/v1/organizations/${organizationId}/membership/me`);
  }

  public addOrganizationMember<T = unknown>(
    organizationId: string,
    payload: { userId?: string; email?: string; role: string }
  ): Promise<T> {
    return this.post<T>(`/api/v1/organizations/${organizationId}/members`, payload);
  }

  public changeOrganizationMemberRole<T = unknown>(
    organizationId: string,
    targetUserId: string,
    role: string
  ): Promise<T> {
    return this.patch<T>(`/api/v1/organizations/${organizationId}/members/${targetUserId}/role`, {
      role,
    });
  }

  public removeOrganizationMember(organizationId: string, targetUserId: string): Promise<unknown> {
    return this.delete(`/api/v1/organizations/${organizationId}/members/${targetUserId}`);
  }

  public transferOrganizationOwnership(organizationId: string, newOwnerUserId: string): Promise<unknown> {
    return this.post(`/api/v1/organizations/${organizationId}/transfer-ownership`, {
      newOwnerUserId,
    });
  }

  public leaveOrganization(organizationId: string): Promise<unknown> {
    return this.post(`/api/v1/organizations/${organizationId}/leave`, {});
  }

  public listOrganizationInvitations<T = unknown>(organizationId: string): Promise<T> {
    return this.get<T>(`/api/v1/organizations/${organizationId}/invitations`);
  }

  public createOrganizationInvitation<T = unknown>(
    organizationId: string,
    payload: { email: string; roleId: string }
  ): Promise<T> {
    return this.post<T>(`/api/v1/organizations/${organizationId}/invitations`, payload);
  }

  public revokeOrganizationInvitation(organizationId: string, invitationId: string): Promise<unknown> {
    return this.delete(`/api/v1/organizations/${organizationId}/invitations/${invitationId}`);
  }

  public acceptOrganizationInvitation<T = unknown>(token: string): Promise<T> {
    return this.post<T>("/api/v1/invitations/accept", { token });
  }

  public createOrganizationTeam<T = unknown>(
    organizationId: string,
    payload: { name: string; description?: string }
  ): Promise<T> {
    return this.post<T>(`/api/v1/organizations/${organizationId}/teams`, payload);
  }

  public getOrganizationTeam<T = unknown>(organizationId: string, teamId: string): Promise<T> {
    return this.get<T>(`/api/v1/organizations/${organizationId}/teams/${teamId}`);
  }

  public updateOrganizationTeam<T = unknown>(
    organizationId: string,
    teamId: string,
    payload: { name?: string; description?: string }
  ): Promise<T> {
    return this.patch<T>(`/api/v1/organizations/${organizationId}/teams/${teamId}`, payload);
  }

  public deleteOrganizationTeam(organizationId: string, teamId: string): Promise<unknown> {
    return this.delete(`/api/v1/organizations/${organizationId}/teams/${teamId}`);
  }

  public listTeamMembers<T = unknown>(organizationId: string, teamId: string): Promise<T> {
    return this.get<T>(`/api/v1/organizations/${organizationId}/teams/${teamId}/members`);
  }

  public addTeamMember<T = unknown>(
    organizationId: string,
    teamId: string,
    payload: { userId: string; roleId: string }
  ): Promise<T> {
    return this.post<T>(`/api/v1/organizations/${organizationId}/teams/${teamId}/members`, payload);
  }

  public changeTeamMemberRole<T = unknown>(
    organizationId: string,
    teamId: string,
    memberId: string,
    roleId: string
  ): Promise<T> {
    return this.patch<T>(
      `/api/v1/organizations/${organizationId}/teams/${teamId}/members/${memberId}/role`,
      { roleId }
    );
  }

  public removeTeamMember(organizationId: string, teamId: string, memberId: string): Promise<unknown> {
    return this.delete(`/api/v1/organizations/${organizationId}/teams/${teamId}/members/${memberId}`);
  }

  public createOrganizationRole<T = unknown>(
    organizationId: string,
    payload: { name: string; description?: string; scope: "SYSTEM" | "ORGANIZATION" | "TEAM" }
  ): Promise<T> {
    return this.post<T>(`/api/v1/organizations/${organizationId}/roles`, payload);
  }

  public updateOrganizationRole<T = unknown>(
    organizationId: string,
    roleId: string,
    payload: { name?: string; description?: string; scope?: "SYSTEM" | "ORGANIZATION" | "TEAM" }
  ): Promise<T> {
    return this.patch<T>(`/api/v1/organizations/${organizationId}/roles/${roleId}`, payload);
  }

  public deleteOrganizationRole(organizationId: string, roleId: string): Promise<unknown> {
    return this.delete(`/api/v1/organizations/${organizationId}/roles/${roleId}`);
  }

  public assignRolePermission<T = unknown>(
    organizationId: string,
    roleId: string,
    permissionCode: string
  ): Promise<T> {
    return this.post<T>(`/api/v1/organizations/${organizationId}/roles/${roleId}/permissions`, {
      permissionCode,
    });
  }

  public removeRolePermission<T = unknown>(
    organizationId: string,
    roleId: string,
    permissionCode: string
  ): Promise<T> {
    return this.delete<T>(
      `/api/v1/organizations/${organizationId}/roles/${roleId}/permissions/${encodeURIComponent(permissionCode)}`
    );
  }

  public getUserProfile<T = unknown>(): Promise<T> {
    return this.get<T>("/api/v1/users/me");
  }

  public updateUserProfile<T = unknown>(payload: { firstName?: string; lastName?: string }): Promise<T> {
    return this.patch<T>("/api/v1/users/me", payload);
  }

  public changeUsername<T = unknown>(username: string): Promise<T> {
    return this.patch<T>("/api/v1/users/me/username", { username });
  }

  public requestEmailChange<T = unknown>(newEmail: string): Promise<T> {
    return this.post<T>("/api/v1/users/me/email/request", { newEmail });
  }

  public verifyEmailChange<T = unknown>(token: string): Promise<T> {
    return this.post<T>("/api/v1/users/me/email/verify", { token });
  }

  public changePassword<T = unknown>(payload: {
    currentPassword: string;
    newPassword: string;
  }): Promise<T> {
    return this.post<T>("/api/v1/users/me/password", payload);
  }

  public logoutAllDevices<T = unknown>(): Promise<T> {
    return this.post<T>("/api/v1/auth/logout-all", {});
  }

  public deactivateAccount<T = unknown>(): Promise<T> {
    return this.post<T>("/api/v1/users/me/deactivate", {});
  }

  // Source Control Installations, Selective Sync & File Content
  public getCurrentInstallation<T = unknown>(workspaceId?: string): Promise<T> {
    const qs = workspaceId ? `?workspaceId=${encodeURIComponent(workspaceId)}` : "";
    return this.get<T>(`/api/v1/installations/current${qs}`);
  }

  public discoverInstallations<T = unknown>(workspaceId?: string): Promise<T> {
    const qs = workspaceId ? `?workspaceId=${encodeURIComponent(workspaceId)}` : "";
    return this.get<T>(`/api/v1/installations/discover${qs}`);
  }

  public claimInstallation<T = unknown>(payload: {
    installationId: number;
    workspaceId?: string;
  }): Promise<T> {
    return this.post<T>("/api/v1/installations/claim", payload);
  }

  public autoOnboardInstallation<T = unknown>(payload?: {
    installationId?: number;
    workspaceId?: string;
  }): Promise<T> {
    return this.post<T>("/api/v1/installations/auto-onboard", payload || {});
  }

  public reconcileInstallation<T = unknown>(installationId: number, workspaceId?: string): Promise<T> {
    const qs = workspaceId ? `?workspaceId=${encodeURIComponent(workspaceId)}` : "";
    return this.post<T>(`/api/v1/installations/${installationId}/reconcile${qs}`, {});
  }

  public syncRepositoryCommits<T = unknown>(
    repositoryId: string,
    params?: { workspaceId?: string; branch?: string }
  ): Promise<T> {
    const qs = new URLSearchParams();
    if (params?.workspaceId) qs.set("workspaceId", params.workspaceId);
    if (params?.branch) qs.set("branch", params.branch);
    const suffix = qs.toString() ? `?${qs.toString()}` : "";
    return this.post<T>(`/api/v1/repositories/${repositoryId}/sync/commits${suffix}`, {});
  }

  public syncRepositoryPullRequests<T = unknown>(
    repositoryId: string,
    workspaceId?: string
  ): Promise<T> {
    const qs = workspaceId ? `?workspaceId=${encodeURIComponent(workspaceId)}` : "";
    return this.post<T>(`/api/v1/repositories/${repositoryId}/sync/pull-requests${qs}`, {});
  }

  public async getRepositoryFileContent(
    repositoryId: string,
    filePath: string,
    params?: { workspaceId?: string; ref?: string }
  ): Promise<string> {
    const cleanPath = filePath.replace(/^\/+/, "").split("/").map(encodeURIComponent).join("/");
    const qs = new URLSearchParams();
    if (params?.workspaceId) qs.set("workspaceId", params.workspaceId);
    if (params?.ref) qs.set("ref", params.ref);
    const suffix = qs.toString() ? `?${qs.toString()}` : "";
    const res = await this.requestRaw(
      `/api/v1/repositories/${repositoryId}/contents/${cleanPath}${suffix}`,
      { method: "GET" }
    );
    return res.text();
  }

  // AI Service Indexing, Deep Drilldowns & Cross-Repo Dependencies
  public enqueueAiIndex<T = unknown>(payload: {
    repository_id: string;
    commit_sha: string;
    files: Array<{ file_path: string; content?: string | null; status?: string }>;
  }): Promise<T> {
    return this.post<T>("/api/v1/ai/index/enqueue", payload);
  }

  public triggerAiPushSync<T = unknown>(payload: {
    repository_id: string;
    commit_sha: string;
    ref?: string;
    files: Array<{ file_path: string; status: string; content?: string | null }>;
    author_name?: string;
    author_email?: string;
    commit_message?: string;
    generate_docs?: boolean;
  }): Promise<T> {
    return this.post<T>("/api/v1/ai/sync/push", payload);
  }

  public getAiJobStatus<T = unknown>(jobId: string): Promise<T> {
    return this.get<T>(`/api/v1/ai/jobs/${encodeURIComponent(jobId)}`);
  }

  public getAiAnalysisSecurity<T = unknown>(analysisId: string): Promise<T> {
    return this.get<T>(`/api/v1/ai/analyses/${encodeURIComponent(analysisId)}/security`);
  }

  public getAiAnalysisReliability<T = unknown>(analysisId: string): Promise<T> {
    return this.get<T>(`/api/v1/ai/analyses/${encodeURIComponent(analysisId)}/reliability`);
  }

  public getAiAnalysisActions<T = unknown>(analysisId: string): Promise<T> {
    return this.get<T>(`/api/v1/ai/analyses/${encodeURIComponent(analysisId)}/actions`);
  }

  public getAiTestImpact<T = unknown>(analysisId: string): Promise<T> {
    return this.get<T>(`/api/v1/ai/test-impact/${encodeURIComponent(analysisId)}`);
  }

  public getAiMergeReadiness<T = unknown>(analysisId: string): Promise<T> {
    return this.get<T>(`/api/v1/ai/merge-readiness/${encodeURIComponent(analysisId)}`);
  }

  public getAiActionPatch<T = unknown>(actionId: string): Promise<T> {
    return this.get<T>(`/api/v1/ai/actions/${encodeURIComponent(actionId)}/patch`);
  }

  public getAiActionEffectiveness<T = unknown>(actionId: string): Promise<T> {
    return this.get<T>(`/api/v1/ai/actions/${encodeURIComponent(actionId)}/effectiveness`);
  }

  public listAiRepositoryDependencies<T = unknown>(
    repositoryId: string,
    params?: { role?: "source" | "target" | "both"; state?: string }
  ): Promise<T> {
    const qs = new URLSearchParams();
    if (params?.role) qs.set("role", params.role);
    if (params?.state) qs.set("state", params.state);
    const suffix = qs.toString() ? `?${qs.toString()}` : "";
    return this.get<T>(`/api/v1/ai/repositories/${encodeURIComponent(repositoryId)}/dependencies${suffix}`);
  }

  public registerAiRepositoryDependency<T = unknown>(
    repositoryId: string,
    payload: {
      source_repository_id: string;
      target_repository_id: string;
      dependency_type: string;
      evidence_type?: string;
      confidence?: string;
      source_reference?: string;
      target_reference?: string;
      evidence_file_path?: string;
      evidence_excerpt?: string;
      commit_sha?: string;
    }
  ): Promise<T> {
    return this.post<T>(
      `/api/v1/ai/repositories/${encodeURIComponent(repositoryId)}/dependencies`,
      payload
    );
  }

  public getAiDistributedImpact<T = unknown>(
    repositoryId: string,
    params?: { pr_number?: number; commit_sha?: string }
  ): Promise<T> {
    const qs = new URLSearchParams();
    if (params?.pr_number !== undefined) qs.set("pr_number", String(params.pr_number));
    if (params?.commit_sha) qs.set("commit_sha", params.commit_sha);
    const suffix = qs.toString() ? `?${qs.toString()}` : "";
    return this.get<T>(
      `/api/v1/ai/repositories/${encodeURIComponent(repositoryId)}/distributed-impact${suffix}`
    );
  }

  public getBaseUrl(): string {
    return this.baseUrl;
  }
}

export const apiClient = new ApiClient(GATEWAY_URL);

