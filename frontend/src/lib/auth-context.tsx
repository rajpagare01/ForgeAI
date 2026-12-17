"use client";

import React, { createContext, useContext, useEffect, useState, useCallback } from "react";
import { User, AuthResponse, GitHubStatusResponse, GitHubIdentityDto } from "@/types";
import { apiClient } from "./api-client";
import { workspaceCache } from "./workspace-cache";

interface AuthContextType {
  user: User | null;
  accessToken: string | null;
  isAuthenticated: boolean;
  isLoading: boolean;
  githubStatus: GitHubStatusResponse | null;
  login: (identifier: string, password: string) => Promise<{ mfaRequired?: boolean; mfaChallengeToken?: string } | void>;
  completeMfaLogin: (mfaChallengeToken: string, code: string) => Promise<void>;
  register: (fullName: string, email: string, password: string, orgName?: string) => Promise<void>;
  logout: () => void;
  fetchGitHubStatus: () => Promise<GitHubStatusResponse | null>;
  loginWithGitHub: (code: string, state: string, redirectUri?: string) => Promise<void>;
  linkGitHubAccount: (code: string, state: string, redirectUri?: string) => Promise<GitHubIdentityDto>;
  disconnectGitHubAccount: () => Promise<void>;
}

const AuthContext = createContext<AuthContextType | undefined>(undefined);

export const AuthProvider: React.FC<{ children: React.ReactNode }> = ({ children }) => {
  const [user, setUser] = useState<User | null>(null);
  const [accessToken, setAccessToken] = useState<string | null>(null);
  const [githubStatus, setGithubStatus] = useState<GitHubStatusResponse | null>(null);
  const [isLoading, setIsLoading] = useState<boolean>(true);

  const fetchGitHubStatus = useCallback(async (): Promise<GitHubStatusResponse | null> => {
    if (!apiClient.getAccessToken()) {
      setGithubStatus(null);
      return null;
    }
    try {
      const res = await apiClient.get<GitHubStatusResponse>("/api/v1/auth/github/status");
      setGithubStatus(res);
      return res;
    } catch {
      return null;
    }
  }, []);

  // Initialize session in memory on mount via HttpOnly refresh cookie BFF
  useEffect(() => {
    let cancelled = false;
    const bootstrap = async () => {
      try {
        const memoryToken = apiClient.getAccessToken();
        const storedUser = typeof localStorage !== "undefined" ? localStorage.getItem("forgeai_user") : null;

        if (memoryToken && storedUser) {
          if (!cancelled) {
            setAccessToken(memoryToken);
            setUser(JSON.parse(storedUser));
            void fetchGitHubStatus();
          }
          return;
        }

        if (typeof window !== "undefined") {
          const res = await fetch("/api/auth/session", { credentials: "include", cache: "no-store" });
          if (res.ok) {
            const session = await res.json().catch(() => null);
            if (!cancelled && session?.authenticated && session?.accessToken) {
              apiClient.setAccessToken(session.accessToken);
              setAccessToken(session.accessToken);
              if (session.user) {
                const u = session.user;
                const mappedUser: User = {
                  id: u.id,
                  email: u.email,
                  fullName: u.firstName ? `${u.firstName} ${u.lastName || ""}`.trim() : u.username || u.email,
                  username: u.username,
                  roles: u.roles || [],
                };
                setUser(mappedUser);
                localStorage.setItem("forgeai_user", JSON.stringify(mappedUser));
              } else if (storedUser) {
                setUser(JSON.parse(storedUser));
              }
              void fetchGitHubStatus();
              return;
            }
          }
        }

        if (!cancelled) {
          setAccessToken(null);
          setUser(null);
          setGithubStatus(null);
        }
      } catch (e) {
        console.warn("Auth initialization error:", e);
      } finally {
        if (!cancelled) setIsLoading(false);
      }
    };
    void bootstrap();
    return () => {
      cancelled = true;
    };
  }, [fetchGitHubStatus]);

  const login = useCallback(async (identifier: string, password: string) => {
    setIsLoading(true);
    try {
      const res = await fetch("/api/auth/login", {
        method: "POST",
        credentials: "include",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ action: "login", email: identifier, password }),
      });
      const data = await res.json().catch(() => ({}));
      if (!res.ok) {
        throw new Error(data?.message || data?.error || "Invalid email or password");
      }
      if (data?.mfaRequired && data?.mfaChallengeToken) {
        return { mfaRequired: true, mfaChallengeToken: data.mfaChallengeToken };
      }
      const token = data.accessToken || data.tokens?.accessToken;
      const userData = data.user;

      if (token) {
        apiClient.setAccessToken(token);
        setAccessToken(token);
      }
      if (userData) {
        const mappedUser: User = {
          id: userData.id,
          email: userData.email,
          fullName: userData.firstName
            ? `${userData.firstName} ${userData.lastName || ""}`.trim()
            : userData.username || identifier,
          username: userData.username,
          roles: userData.roles || [],
        };
        setUser(mappedUser);
        localStorage.setItem("forgeai_user", JSON.stringify(mappedUser));
      }
      fetchGitHubStatus();
    } finally {
      setIsLoading(false);
    }
  }, [fetchGitHubStatus]);

  const completeMfaLogin = useCallback(async (mfaChallengeToken: string, code: string) => {
    setIsLoading(true);
    try {
      const res = await fetch("/api/auth/login", {
        method: "POST",
        credentials: "include",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ action: "mfa", mfaChallengeToken, code }),
      });
      const data = await res.json().catch(() => ({}));
      if (!res.ok) {
        throw new Error(data?.message || data?.error || "Invalid authenticator code");
      }
      const token = data.accessToken || data.tokens?.accessToken;
      const userData = data.user;
      if (token) {
        apiClient.setAccessToken(token);
        setAccessToken(token);
      }
      if (userData) {
        const mappedUser: User = {
          id: userData.id,
          email: userData.email,
          fullName: userData.firstName
            ? `${userData.firstName} ${userData.lastName || ""}`.trim()
            : userData.username || userData.email,
          username: userData.username,
          roles: userData.roles || [],
        };
        setUser(mappedUser);
        localStorage.setItem("forgeai_user", JSON.stringify(mappedUser));
      }
      fetchGitHubStatus();
    } finally {
      setIsLoading(false);
    }
  }, [fetchGitHubStatus]);

  const loginWithGitHub = useCallback(
    async (code: string, state: string, redirectUri?: string) => {
      setIsLoading(true);
      try {
        const res = await fetch("/api/auth/login", {
          method: "POST",
          credentials: "include",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ action: "github", code, state, redirectUri }),
        });
        const data = await res.json().catch(() => ({}));
        if (!res.ok) {
          throw new Error(data?.message || data?.error || "GitHub authentication failed");
        }
        const token = data.accessToken || data.tokens?.accessToken;
        const refreshToken = data.refreshToken || data.tokens?.refreshToken;
        const userData = data.user;

        if (token) {
          apiClient.setAccessToken(token);
          setAccessToken(token);
        }
        if (refreshToken) {
          apiClient.setRefreshToken(refreshToken);
        }
        if (userData) {
          const mappedUser: User = {
            id: userData.id,
            email: userData.email,
            fullName: userData.firstName
              ? `${userData.firstName} ${userData.lastName || ""}`.trim()
              : userData.username || userData.email,
            username: userData.username,
            roles: userData.roles || [],
          };
          setUser(mappedUser);
          localStorage.setItem("forgeai_user", JSON.stringify(mappedUser));
        }

        fetchGitHubStatus();
      } finally {
        setIsLoading(false);
      }
    },
    [fetchGitHubStatus]
  );

  const linkGitHubAccount = useCallback(
    async (code: string, state: string, redirectUri?: string): Promise<GitHubIdentityDto> => {
      const identity = await apiClient.post<GitHubIdentityDto>(
        "/api/v1/auth/github/link",
        { code, state, redirectUri }
      );
      setGithubStatus({ linked: true, identity });
      return identity;
    },
    []
  );

  const disconnectGitHubAccount = useCallback(async () => {
    await apiClient.post("/api/v1/auth/github/disconnect", {});
    setGithubStatus({ linked: false, identity: null });
  }, []);

  const register = useCallback(
    async (fullName: string, email: string, password: string, orgName?: string) => {
      setIsLoading(true);
      try {
        const parts = fullName.trim().split(/\s+/);
        const firstName = parts[0] || "Forge";
        const lastName = parts.slice(1).join(" ") || "Engineer";
        const rawUsername = email.split("@")[0].replace(/[^a-zA-Z0-9_-]/g, "_");
        const username =
          rawUsername.length >= 3
            ? rawUsername.substring(0, 50)
            : `${rawUsername}_dev`;

        await apiClient.post<any>(
          "/api/v1/auth/register",
          {
            email,
            username,
            password,
            firstName,
            lastName,
          },
          { skipAuth: true }
        );

        // Immediately authenticate with newly created credentials
        await login(email, password);

        // If organization name was provided during registration, create it
        if (orgName && orgName.trim()) {
          try {
            const orgSlug = orgName.trim().toLowerCase().replace(/[^a-z0-9]+/g, "-").replace(/^-+|-+$/g, "") || "org-" + Date.now();
            await apiClient.post<any>("/api/v1/organizations", {
              name: orgName.trim(),
              slug: orgSlug,
              description: `Organization ${orgName.trim()}`,
            });
          } catch (orgErr) {
            console.error("Failed to automatically create initial organization:", orgErr);
          }
        }
      } finally {
        setIsLoading(false);
      }
    },
    [login]
  );

  const logout = useCallback(() => {
    const token = apiClient.getAccessToken();
    if (typeof window !== "undefined") {
      fetch("/api/auth/logout", {
        method: "POST",
        credentials: "include",
        headers: {
          "Content-Type": "application/json",
          ...(token ? { Authorization: `Bearer ${token}` } : {}),
        },
        body: JSON.stringify({}),
      }).catch((e) => console.warn("Logout notification failed:", e));
    }
    apiClient.setAccessToken(null);
    apiClient.setRefreshToken(null);
    workspaceCache.clearAll();
    apiClient.clearTenantAndAnalysisCaches();
    localStorage.removeItem("forgeai_user");
    setUser(null);
    setAccessToken(null);
    setGithubStatus(null);
    if (typeof window !== "undefined") {
      window.location.href = "/login";
    }
  }, []);

  return (
    <AuthContext.Provider
      value={{
        user,
        accessToken,
        isAuthenticated: !!accessToken,
        isLoading,
        githubStatus,
        login,
        completeMfaLogin,
        register,
        logout,
        fetchGitHubStatus,
        loginWithGitHub,
        linkGitHubAccount,
        disconnectGitHubAccount,
      }}
    >
      {children}
    </AuthContext.Provider>
  );
};

export const useAuth = (): AuthContextType => {
  const context = useContext(AuthContext);
  if (!context) {
    throw new Error("useAuth must be used within an AuthProvider");
  }
  return context;
};
