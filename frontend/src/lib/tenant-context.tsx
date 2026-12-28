"use client";

import React, { createContext, useContext, useEffect, useState, useCallback, useRef } from "react";
import { Organization, Workspace } from "@/types";
import { apiClient } from "./api-client";
import { useAuth } from "./auth-context";
import { workspaceCache } from "./workspace-cache";

interface RawOrganizationDto {
  id: string;
  name: string;
  slug: string;
  role?: string;
  projectsCount?: number;
}

export interface TenantContextType {
  // Workspace abstraction
  activeWorkspace: Workspace | null;
  workspaces: Workspace[];
  isPersonalWorkspace: boolean;
  switchWorkspace: (workspaceId: string) => void;
  switchToPersonalWorkspace: () => void | Promise<void>;
  refreshWorkspaces: () => Promise<void>;

  // Organization backwards compatibility
  currentOrg: Organization | null;
  organizations: Organization[];
  isLoading: boolean;
  switchOrganization: (orgId: string) => void;
  addOrganization: (name: string, description?: string) => Promise<void>;
  refreshOrganizations: () => Promise<void>;
}

const TenantContext = createContext<TenantContextType | undefined>(undefined);

export const TenantProvider: React.FC<{ children: React.ReactNode }> = ({ children }) => {
  const { isAuthenticated, user } = useAuth();
  const [workspaces, setWorkspaces] = useState<Workspace[]>([]);
  const [activeWorkspace, setActiveWorkspace] = useState<Workspace | null>(null);
  const [organizations, setOrganizations] = useState<Organization[]>([]);
  const [currentOrgId, setCurrentOrgId] = useState<string | null>(null);
  const [isLoading, setIsLoading] = useState<boolean>(true);
  const userIdRef = useRef<string | null>(user?.id ?? null);
  const fetchSeqRef = useRef<number>(0);

  useEffect(() => {
    userIdRef.current = user?.id ?? null;
  }, [user?.id]);

  const fetchWorkspacesAndOrgs = useCallback(async (): Promise<{ workspaces: Workspace[]; orgs: Organization[] }> => {
    const seq = ++fetchSeqRef.current;

    if (!apiClient.getAccessToken()) {
      workspaceCache.clearAll();
      setWorkspaces([]);
      setActiveWorkspace(null);
      setOrganizations([]);
      setCurrentOrgId(null);
      setIsLoading(false);
      return { workspaces: [], orgs: [] };
    }

    try {
      setIsLoading(true);

      const [wsSettled, orgSettled] = await Promise.allSettled([
        apiClient.get<Workspace[]>("/api/v1/workspaces"),
        apiClient.get<RawOrganizationDto[]>("/api/v1/organizations"),
      ]);

      if (seq !== fetchSeqRef.current) {
        return { workspaces: [], orgs: [] };
      }

      let loadedWorkspaces: Workspace[] = [];
      if (wsSettled.status === "fulfilled" && Array.isArray(wsSettled.value) && wsSettled.value.length > 0) {
        loadedWorkspaces = wsSettled.value;
      } else {
        try {
          const personalWs = await apiClient.getMyPersonalWorkspace<Workspace>();
          if (seq !== fetchSeqRef.current) {
            return { workspaces: [], orgs: [] };
          }
          if (personalWs && personalWs.id) {
            loadedWorkspaces = [personalWs];
          }
        } catch (persErr) {
          console.warn("Could not load personal workspace from backend:", persErr);
          loadedWorkspaces = [];
        }
      }

      if (seq !== fetchSeqRef.current) {
        return { workspaces: [], orgs: [] };
      }
      setWorkspaces(loadedWorkspaces);

      let loadedOrgs: Organization[] = [];
      if (orgSettled.status === "fulfilled" && Array.isArray(orgSettled.value)) {
        const toOrgRole = (raw?: string): Organization["role"] => {
          const upper = (raw || "").toUpperCase();
          if (upper === "OWNER") return "OWNER";
          if (upper === "ADMIN") return "ADMIN";
          if (upper === "MAINTAINER") return "MAINTAINER";
          if (upper === "DEVELOPER") return "DEVELOPER";
          return "VIEWER";
        };
        loadedOrgs = orgSettled.value.map((item) => ({
          id: item.id,
          name: item.name,
          slug: item.slug,
          role: toOrgRole(item.role),
          projectsCount: item.projectsCount ?? 0,
        }));
      } else if (orgSettled.status === "rejected") {
        console.warn("Could not load organizations list:", orgSettled.reason);
      }
      setOrganizations(loadedOrgs);

      const storedWsId = apiClient.getActiveWorkspaceId();

      let selectedWs: Workspace | null = null;
      if (storedWsId) {
        selectedWs = loadedWorkspaces.find((w) => w.id === storedWsId) || null;
      }
      if (!selectedWs && loadedWorkspaces.length > 0) {
        selectedWs = loadedWorkspaces.find((w) => w.type === "PERSONAL") || loadedWorkspaces[0];
      }

      if (selectedWs) {
        setActiveWorkspace(selectedWs);
        apiClient.setActiveWorkspaceId(selectedWs.id);
        apiClient.setActiveWorkspaceType(selectedWs.type);

        if (selectedWs.type === "ORGANIZATION" && selectedWs.organizationId) {
          setCurrentOrgId(selectedWs.organizationId);
          apiClient.setActiveOrgId(selectedWs.organizationId);
        } else {
          setCurrentOrgId(null);
          apiClient.setActiveOrgId(null);
        }
      } else if (loadedOrgs.length > 0) {
        const org = loadedOrgs[0];
        const syntheticOrgWs: Workspace = {
          id: org.id,
          type: "ORGANIZATION",
          name: org.name,
          organizationId: org.id,
          ownerUserId: userIdRef.current || "",
        };
        setActiveWorkspace(syntheticOrgWs);
        apiClient.setActiveWorkspaceId(org.id);
        apiClient.setActiveWorkspaceType("ORGANIZATION");
        setCurrentOrgId(org.id);
        apiClient.setActiveOrgId(org.id);
      } else {
        setActiveWorkspace(null);
        apiClient.setActiveWorkspaceId(null);
        setCurrentOrgId(null);
        apiClient.setActiveOrgId(null);
      }
      return { workspaces: loadedWorkspaces, orgs: loadedOrgs };
    } catch (err) {
      console.warn("Error initializing tenant context:", err);
      return { workspaces: [], orgs: [] };
    } finally {
      if (seq === fetchSeqRef.current) {
        setIsLoading(false);
      }
    }
  }, []);

  useEffect(() => {
    void fetchWorkspacesAndOrgs();
  }, [isAuthenticated, user?.id, fetchWorkspacesAndOrgs]);

  const switchWorkspace = useCallback(
    (workspaceId: string) => {
      const target = workspaces.find((w) => w.id === workspaceId);
      if (!target) return;

      fetchSeqRef.current += 1;
      workspaceCache.clearAll();
      setActiveWorkspace(target);
      apiClient.setActiveWorkspaceId(target.id);
      apiClient.setActiveWorkspaceType(target.type);

      if (target.type === "ORGANIZATION" && target.organizationId) {
        setCurrentOrgId(target.organizationId);
        apiClient.setActiveOrgId(target.organizationId);
      } else {
        setCurrentOrgId(null);
        apiClient.setActiveOrgId(null);
      }
    },
    [workspaces]
  );

  const switchToPersonalWorkspace = useCallback(async () => {
    const personal = workspaces.find((w) => w.type === "PERSONAL");
    if (personal) {
      switchWorkspace(personal.id);
      return;
    }
    const seq = ++fetchSeqRef.current;
    try {
      const resolved = await apiClient.getMyPersonalWorkspace<Workspace>();
      if (seq !== fetchSeqRef.current) return;
      if (resolved && resolved.id) {
        workspaceCache.clearAll();
        setWorkspaces((prev) =>
          prev.some((w) => w.id === resolved.id) ? prev : [...prev, resolved]
        );
        setActiveWorkspace(resolved);
        apiClient.setActiveWorkspaceId(resolved.id);
        apiClient.setActiveWorkspaceType("PERSONAL");
        setCurrentOrgId(null);
        apiClient.setActiveOrgId(null);
      }
    } catch (err) {
      console.warn("Failed to resolve personal workspace:", err);
    }
  }, [workspaces, switchWorkspace]);

  const switchOrganization = useCallback(
    (orgId: string, overrideWorkspaces?: Workspace[], overrideOrgs?: Organization[]) => {
      const seq = ++fetchSeqRef.current;
      workspaceCache.clearAll();
      const wsSource = overrideWorkspaces || workspaces;
      const orgSource = overrideOrgs || organizations;
      const orgWs = wsSource.find((w) => w.type === "ORGANIZATION" && w.organizationId === orgId);
      if (orgWs) {
        setActiveWorkspace(orgWs);
        apiClient.setActiveWorkspaceId(orgWs.id);
        apiClient.setActiveWorkspaceType(orgWs.type);
        setCurrentOrgId(orgId);
        apiClient.setActiveOrgId(orgId);
      } else {
        const matchedOrg = orgSource.find((o) => o.id === orgId);
        const syntheticOrgWs: Workspace = {
          id: orgId,
          type: "ORGANIZATION",
          name: matchedOrg?.name || "Organization Workspace",
          organizationId: orgId,
          ownerUserId: userIdRef.current || "",
        };
        setActiveWorkspace(syntheticOrgWs);
        apiClient.setActiveWorkspaceId(orgId);
        apiClient.setActiveWorkspaceType("ORGANIZATION");
        setCurrentOrgId(orgId);
        apiClient.setActiveOrgId(orgId);

        void apiClient
          .resolveOrganizationWorkspace<Workspace>(orgId)
          .then((resolvedWs) => {
            if (seq !== fetchSeqRef.current || !resolvedWs?.id) return;
            setWorkspaces((prev) =>
              prev.some((w) => w.id === resolvedWs.id) ? prev : [...prev, resolvedWs]
            );
            setActiveWorkspace((current) =>
              current?.organizationId === orgId ? resolvedWs : current
            );
            apiClient.setActiveWorkspaceId(resolvedWs.id);
            apiClient.setActiveWorkspaceType("ORGANIZATION");
          })
          .catch((err) => {
            console.warn("Could not initialize authoritative organization workspace:", err);
          });
      }
    },
    [workspaces, organizations]
  );

  const addOrganization = useCallback(
    async (name: string, description?: string) => {
      let slug = name
        .toLowerCase()
        .replace(/[^a-z0-9]+/g, "-")
        .replace(/^-|-$/g, "");
      if (slug.length < 3) slug = `${slug}-org`;

      const created = await apiClient.post<RawOrganizationDto>("/api/v1/organizations", {
        name,
        slug,
        description: description || "Managed engineering workspace",
      });

      const newOrg: Organization = {
        id: created.id,
        name: created.name,
        slug: created.slug,
        role: "OWNER",
        projectsCount: 0,
      };

      const { workspaces: loadedWs, orgs: loadedOrgs } = await fetchWorkspacesAndOrgs();
      const mergedOrgs = loadedOrgs.some((o) => o.id === newOrg.id)
        ? loadedOrgs
        : [...loadedOrgs, newOrg];
      setOrganizations(mergedOrgs);
      switchOrganization(newOrg.id, loadedWs, mergedOrgs);
    },
    [fetchWorkspacesAndOrgs, switchOrganization]
  );

  const isPersonalWorkspace = activeWorkspace ? activeWorkspace.type === "PERSONAL" : true;

  const currentOrg: Organization | null = isPersonalWorkspace
    ? null
    : organizations.find((o) => o.id === currentOrgId) || organizations[0] || null;

  return (
    <TenantContext.Provider
      value={{
        activeWorkspace,
        workspaces,
        isPersonalWorkspace,
        switchWorkspace,
        switchToPersonalWorkspace,
        refreshWorkspaces: async () => {
          await fetchWorkspacesAndOrgs();
        },
        currentOrg,
        organizations,
        isLoading,
        switchOrganization,
        addOrganization,
        refreshOrganizations: async () => {
          await fetchWorkspacesAndOrgs();
        },
      }}
    >
      {children}
    </TenantContext.Provider>
  );
};

export const useTenant = (): TenantContextType => {
  const context = useContext(TenantContext);
  if (!context) {
    throw new Error("useTenant must be used within a TenantProvider");
  }
  return context;
};
