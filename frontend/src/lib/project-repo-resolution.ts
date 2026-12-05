export interface PersistedProjectRepoLinkRef {
  id?: string;
  projectId?: string;
  repositoryId?: string | null;
  repositoryName?: string | null;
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
    };

/**
 * Resolves the repository to use for a project action strictly from persisted
 * project_repository_links matched by repositoryId within the active workspace's
 * authorized repositories. Never falls back to workspaceRepos[0].
 */
export function resolveProjectRepositoryTarget(params: {
  projectId?: string | null;
  projectLinks: PersistedProjectRepoLinkRef[] | null | undefined;
  projectLinksStatus?: "idle" | "loading" | "ready" | "error";
  workspaceRepos: WorkspaceRepositoryRef[];
  preferredRepoId?: string | null;
}): ProjectRepoResolutionResult {
  const { projectLinks, projectLinksStatus, workspaceRepos, preferredRepoId } = params;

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
    if (repo?.id) {
      wsById.set(repo.id, repo);
    }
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

  for (const link of links) {
    const linkRepoId = link?.repositoryId || (link as any)?.id || null;
    if (linkRepoId && wsById.has(linkRepoId)) {
      const matched = wsById.get(linkRepoId)!;
      if (!resolvedRepos.some((r) => r.id === matched.id)) {
        resolvedRepos.push(matched);
      }
    } else {
      missingNamesOrIds.push(link?.repositoryName || linkRepoId || "unknown repository");
    }
  }

  if (resolvedRepos.length === 0) {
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
