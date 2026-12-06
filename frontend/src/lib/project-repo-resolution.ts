export interface PersistedProjectRepoLinkRef {
  id?: string;
  projectId?: string | null;
  repositoryId?: string | null;
  repositoryName?: string | null;
  workspaceId?: string | null;
}

export interface WorkspaceRepositoryRef {
  id: string;
  name?: string;
  fullName?: string;
  defaultBranch?: string | null;
  workspaceId?: string | null;
  organizationId?: string | null;
}

export type ProjectRepoResolutionResult =
  | {
      status: "RESOLVED";
      repository: WorkspaceRepositoryRef;
      linkedRepos: WorkspaceRepositoryRef[];
    }
  | {
      status: "AMBIGUOUS";
      linkedRepos: WorkspaceRepositoryRef[];
      errorMessage: string;
    }
  | {
      status: "MISSING_LINK";
      linkedRepos: WorkspaceRepositoryRef[];
      errorMessage: string;
    }
  | {
      status: "INACCESSIBLE_OR_UNRESOLVED";
      linkedRepos: WorkspaceRepositoryRef[];
      missingLinkIds: string[];
      errorMessage: string;
      requiresScopeVerification?: boolean;
    };

/**
 * Resolves the repository to use for a project action strictly from verified
 * project-scoped repository links matched by repositoryId within the active workspace's
 * authorized repositories. Never falls back to workspaceRepos[0], never accepts links
 * belonging to a different project, and never trusts unscoped legacy records without
 * project-scoped verification.
 */
export function resolveProjectRepositoryTarget(params: {
  projectId?: string | null;
  projectLinks: PersistedProjectRepoLinkRef[] | null | undefined;
  projectLinksStatus?: "idle" | "loading" | "ready" | "error";
  workspaceRepos: WorkspaceRepositoryRef[];
  preferredRepoId?: string | null;
  verifiedProjectScoped?: boolean;
  activeWorkspaceId?: string | null;
}): ProjectRepoResolutionResult {
  const {
    projectId,
    projectLinks,
    projectLinksStatus,
    workspaceRepos,
    preferredRepoId,
    verifiedProjectScoped = false,
    activeWorkspaceId = null,
  } = params;

  const targetProjectId = typeof projectId === "string" ? projectId.trim() : "";
  if (!targetProjectId) {
    return {
      status: "INACCESSIBLE_OR_UNRESOLVED",
      linkedRepos: [],
      missingLinkIds: [],
      errorMessage:
        "Select a project before running repository actions.",
    };
  }

  if (projectLinksStatus === "idle" || projectLinksStatus === "loading") {
    return {
      status: "INACCESSIBLE_OR_UNRESOLVED",
      linkedRepos: [],
      missingLinkIds: [],
      errorMessage:
        "Verifying this project's linked repositories. Please wait before running repository actions.",
    };
  }

  if (projectLinksStatus === "error") {
    return {
      status: "INACCESSIBLE_OR_UNRESOLVED",
      linkedRepos: [],
      missingLinkIds: [],
      errorMessage:
        "Could not verify the project's linked repository right now. Retry loading project links before running repository actions.",
    };
  }

  const links = Array.isArray(projectLinks) ? projectLinks : [];
  const wsById = new Map<string, WorkspaceRepositoryRef>();
  for (const repo of workspaceRepos || []) {
    if (!repo?.id) continue;
    if (activeWorkspaceId && repo.workspaceId && repo.workspaceId !== activeWorkspaceId) {
      continue;
    }
    wsById.set(repo.id, repo);
  }

  if (links.length === 0) {
    return {
      status: "MISSING_LINK",
      linkedRepos: [],
      errorMessage:
        "This project has no linked repository. Link a workspace repository from the Project Board first before attaching code links or syncing commits.",
    };
  }

  const resolvedRepos: WorkspaceRepositoryRef[] = [];
  const missingNamesOrIds: string[] = [];
  const rejectedCrossProjectIds: string[] = [];
  let requiresScopeVerification = false;

  for (const link of links) {
    if (!link) continue;

    // 1. Reject any link whose projectId belongs to another project
    if (link.projectId && link.projectId !== targetProjectId) {
      rejectedCrossProjectIds.push(String(link.projectId));
      continue;
    }

    // 2. If a legacy link omits projectId and did not come from the project-scoped API,
    // require explicit verification via the project-scoped API.
    if (!link.projectId && !verifiedProjectScoped) {
      requiresScopeVerification = true;
      missingNamesOrIds.push(link.repositoryName || link.repositoryId || "unscoped link");
      continue;
    }

    // 3. Never fall back from repositoryId to link.id (link row PK).
    const linkRepoId = link.repositoryId ? String(link.repositoryId).trim() : "";
    if (linkRepoId && wsById.has(linkRepoId)) {
      const matched = wsById.get(linkRepoId)!;
      if (!resolvedRepos.some((r) => r.id === matched.id)) {
        resolvedRepos.push(matched);
      }
    } else {
      missingNamesOrIds.push(link.repositoryName || linkRepoId || "unknown repository");
    }
  }

  if (resolvedRepos.length === 0) {
    if (rejectedCrossProjectIds.length > 0 && missingNamesOrIds.length === 0) {
      return {
        status: "INACCESSIBLE_OR_UNRESOLVED",
        linkedRepos: [],
        missingLinkIds: rejectedCrossProjectIds,
        errorMessage:
          "Stale repository links from another project were rejected. Wait for this project's links to finish loading or re-link a repository.",
      };
    }
    if (requiresScopeVerification) {
      return {
        status: "INACCESSIBLE_OR_UNRESOLVED",
        linkedRepos: [],
        missingLinkIds: missingNamesOrIds,
        requiresScopeVerification: true,
        errorMessage:
          "Project repository association lacks project scope and must be verified through the project-scoped repositories endpoint.",
      };
    }
    return {
      status: "INACCESSIBLE_OR_UNRESOLVED",
      linkedRepos: [],
      missingLinkIds: missingNamesOrIds,
      errorMessage: `Linked repository (${missingNamesOrIds.join(", ")}) could not be verified or is not accessible in the active workspace. Re-link a valid repository or retry.`,
    };
  }

  if (preferredRepoId) {
    const picked = resolvedRepos.find((r) => r.id === preferredRepoId);
    if (picked) {
      return {
        status: "RESOLVED",
        repository: picked,
        linkedRepos: resolvedRepos,
      };
    }
    return {
      status: "INACCESSIBLE_OR_UNRESOLVED",
      linkedRepos: resolvedRepos,
      missingLinkIds: [preferredRepoId],
      errorMessage:
        "Selected repository is not linked to this project in the active workspace. Choose a linked repository and retry.",
    };
  }

  if (resolvedRepos.length > 1) {
    return {
      status: "AMBIGUOUS",
      linkedRepos: resolvedRepos,
      errorMessage:
        "Multiple repositories are linked to this project. Select which linked repository to use before continuing.",
    };
  }

  return {
    status: "RESOLVED",
    repository: resolvedRepos[0],
    linkedRepos: resolvedRepos,
  };
}

/**
 * Verifies legacy or unscoped project link payloads via the authoritative project-scoped API
 * (`/api/v1/projects/{projectId}/repositories`) before resolving a repository target.
 */
export async function verifyAndResolveProjectRepositoryTarget(params: {
  projectId: string;
  projectLinks: PersistedProjectRepoLinkRef[] | null | undefined;
  projectLinksStatus?: "idle" | "loading" | "ready" | "error";
  workspaceRepos: WorkspaceRepositoryRef[];
  preferredRepoId?: string | null;
  verifiedProjectScoped?: boolean;
  activeWorkspaceId?: string | null;
  fetchProjectScopedLinks: (projectId: string) => Promise<PersistedProjectRepoLinkRef[]>;
}): Promise<{ resolution: ProjectRepoResolutionResult; verifiedLinks?: PersistedProjectRepoLinkRef[] }> {
  const initial = resolveProjectRepositoryTarget(params);
  if (
    initial.status === "INACCESSIBLE_OR_UNRESOLVED" &&
    initial.requiresScopeVerification
  ) {
    try {
      const scopedLinks = await params.fetchProjectScopedLinks(params.projectId);
      const resolution = resolveProjectRepositoryTarget({
        ...params,
        projectLinks: Array.isArray(scopedLinks) ? scopedLinks : [],
        projectLinksStatus: "ready",
        verifiedProjectScoped: true,
      });
      return { resolution, verifiedLinks: Array.isArray(scopedLinks) ? scopedLinks : [] };
    } catch {
      return {
        resolution: resolveProjectRepositoryTarget({
          ...params,
          projectLinksStatus: "error",
        }),
      };
    }
  }
  return { resolution: initial };
}
