"use client";

import React, { createContext, useContext, useEffect, useState, useCallback, useRef } from "react";
import { User, GitHubStatusResponse, GitHubIdentityDto } from "@/types";
import { apiClient } from "./api-client";
import { workspaceCache } from "./workspace-cache";

interface AuthUserPayload {
  id: string;
  email: string;
  firstName?: string;
  lastName?: string;
  username?: string;
  roles?: string[];
}

interface AuthEndpointResponse {
  mfaRequired?: boolean;
  mfaChallengeToken?: string;
  accessToken?: string;
  refreshToken?: string;
  tokens?: { accessToken?: string; refreshToken?: string };
  user?: AuthUserPayload;
  message?: string;
  error?: string;
}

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

function mapUserPayload(u: AuthUserPayload, fallbackName?: string): User {
  const fullName = u.firstName
    ? `${u.firstName} ${u.lastName || ""}`.trim()
    : u.username || fallbackName || u.email;
  return {
    id: u.id,
    email: u.email,
    fullName,
    username: u.username,
    roles: Array.isArray(u.roles) ? u.roles : [],
  };
}

function safeReadStoredUser(): User | null {
  if (typeof localStorage === "undefined") return null;
  try {
    const raw = localStorage.getItem("forgeai_user");
    if (!raw) return null;
    const parsed = JSON.parse(raw) as Partial<User>;
    if (parsed && typeof parsed.id === "string" && typeof parsed.email === "string") {
      return {
        id: parsed.id,
        email: parsed.email,
        fullName: parsed.fullName || parsed.username || parsed.email,
        username: parsed.username,
        roles: Array.isArray(parsed.roles) ? parsed.roles : [],
      };
    }
    return null;
  } catch (err) {
    console.warn("Corrupted forgeai_user in localStorage; clearing:", err);
    try {
      localStorage.removeItem("forgeai_user");
    } catch {
      // ignore storage restrictions
    }
    return null;
  }
}

export const AuthProvider: React.FC<{ children: React.ReactNode }> = ({ children }) => {
  const [user, setUser] = useState<User | null>(null);
  const [accessToken, setAccessToken] = useState<string | null>(null);
  const [githubStatus, setGithubStatus] = useState<GitHubStatusResponse | null>(null);
  const [isLoading, setIsLoading] = useState<boolean>(true);
  const githubStatusSeqRef = useRef(0);
  const loggingOutRef = useRef(false);

  const fetchGitHubStatus = useCallback(async (): Promise<GitHubStatusResponse | null> => {
    if (!apiClient.getAccessToken()) {
      setGithubStatus(null);
      return null;
    }
    const seq = ++githubStatusSeqRef.current;
    try {
      const res = await apiClient.get<GitHubStatusResponse>("/api/v1/auth/github/status");
      if (seq === githubStatusSeqRef.current) {
        setGithubStatus(res);
      }
      return res;
    } catch (err) {
      console.warn("GitHub status check failed:", err);
      return null;
    }
  }, []);

  const applyAuthenticatedSession = useCallback(
    (data: AuthEndpointResponse, fallbackName?: string) => {
      const token = data.accessToken || data.tokens?.accessToken;
      const userData = data.user;
      const prevUser = safeReadStoredUser();
      if (prevUser && userData?.id && prevUser.id !== userData.id) {
        workspaceCache.clearAll();
        apiClient.clearTenantAndAnalysisCaches();
      }
      if (token) {
        apiClient.setAccessToken(token);
        setAccessToken(token);
      }
      if (userData) {
        const mappedUser = mapUserPayload(userData, fallbackName);
        setUser(mappedUser);
        try {
          localStorage.setItem("forgeai_user", JSON.stringify(mappedUser));
        } catch {
          // ignore storage restrictions
        }
      }
      loggingOutRef.current = false;
      void fetchGitHubStatus();
    },
    [fetchGitHubStatus]
  );

  // Initialize session in memory on mount via HttpOnly refresh cookie BFF
  useEffect(() => {
    let cancelled = false;
    const bootstrap = async () => {
      try {
        const memoryToken = apiClient.getAccessToken();
        const storedUser = safeReadStoredUser();

        if (memoryToken && storedUser) {
          if (!cancelled) {
            setAccessToken(memoryToken);
            setUser(storedUser);
            void fetchGitHubStatus();
          }
          return;
        }

        if (typeof window !== "undefined") {
          const res = await fetch("/api/auth/session", { credentials: "include", cache: "no-store" });
          if (res.ok) {
            const session = (await res.json().catch(() => null)) as {
              authenticated?: boolean;
              accessToken?: string;
              user?: AuthUserPayload | null;
            } | null;
            if (!cancelled && session?.authenticated && session?.accessToken) {
              apiClient.setAccessToken(session.accessToken);
              setAccessToken(session.accessToken);
              if (session.user) {
                const mappedUser = mapUserPayload(session.user);
                setUser(mappedUser);
                try {
                  localStorage.setItem("forgeai_user", JSON.stringify(mappedUser));
                } catch {
                  // ignore storage restrictions
                }
              } else if (storedUser) {
                setUser(storedUser);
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

  const login = useCallback(
    async (identifier: string, password: string) => {
      setIsLoading(true);
      try {
        const res = await fetch("/api/auth/login", {
          method: "POST",
          credentials: "include",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ action: "login", email: identifier, password }),
        });
        const data = (await res.json().catch(() => ({}))) as AuthEndpointResponse;
        if (!res.ok) {
          throw new Error(data?.message || data?.error || "Invalid email or password");
        }
        if (data?.mfaRequired && data?.mfaChallengeToken) {
          return { mfaRequired: true, mfaChallengeToken: data.mfaChallengeToken };
        }
        applyAuthenticatedSession(data, identifier);
      } finally {
        setIsLoading(false);
      }
    },
    [applyAuthenticatedSession]
  );

  const completeMfaLogin = useCallback(
    async (mfaChallengeToken: string, code: string) => {
      setIsLoading(true);
      try {
        const res = await fetch("/api/auth/login", {
          method: "POST",
          credentials: "include",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ action: "mfa", mfaChallengeToken, code }),
        });
        const data = (await res.json().catch(() => ({}))) as AuthEndpointResponse;
        if (!res.ok) {
          throw new Error(data?.message || data?.error || "Invalid authenticator code");
        }
        applyAuthenticatedSession(data);
      } finally {
        setIsLoading(false);
      }
    },
    [applyAuthenticatedSession]
  );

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
        const data = (await res.json().catch(() => ({}))) as AuthEndpointResponse;
        if (!res.ok) {
          throw new Error(data?.message || data?.error || "GitHub authentication failed");
        }
        applyAuthenticatedSession(data);
      } finally {
        setIsLoading(false);
      }
    },
    [applyAuthenticatedSession]
  );

  const linkGitHubAccount = useCallback(
    async (code: string, state: string, redirectUri?: string): Promise<GitHubIdentityDto> => {
      const identity = await apiClient.post<GitHubIdentityDto>("/api/v1/auth/github/link", {
        code,
        state,
        redirectUri,
      });
      setGithubStatus({ linked: true, identity });
      return identity;
    },
    []
  );

  const disconnectGitHubAccount = useCallback(async () => {
    await apiClient.post("/api/v1/auth/github/disconnect", {});
    githubStatusSeqRef.current += 1;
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
          rawUsername.length >= 3 ? rawUsername.substring(0, 50) : `${rawUsername}_dev`;

        await apiClient.post(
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
          const orgSlug =
            orgName
              .trim()
              .toLowerCase()
              .replace(/[^a-z0-9]+/g, "-")
              .replace(/^-+|-+$/g, "") || `org-${Date.now()}`;
          await apiClient.post("/api/v1/organizations", {
            name: orgName.trim(),
            slug: orgSlug.length >= 3 ? orgSlug : `${orgSlug}-org`,
            description: `Organization ${orgName.trim()}`,
          });
        }
      } finally {
        setIsLoading(false);
      }
    },
    [login]
  );

  const logout = useCallback(() => {
    if (loggingOutRef.current) return;
    loggingOutRef.current = true;
    githubStatusSeqRef.current += 1;
    const token = apiClient.getAccessToken();

    const finishRedirect = () => {
      apiClient.setAccessToken(null);
      apiClient.setRefreshToken(null);
      workspaceCache.clearAll();
      apiClient.clearTenantAndAnalysisCaches();
      try {
        localStorage.removeItem("forgeai_user");
      } catch {
        // ignore storage restrictions
      }
      setUser(null);
      setAccessToken(null);
      setGithubStatus(null);
      if (typeof window !== "undefined") {
        window.location.href = "/login";
      }
    };

    if (typeof window !== "undefined") {
      const controller = new AbortController();
      const timeout = setTimeout(() => controller.abort(), 2500);
      void fetch("/api/auth/logout", {
        method: "POST",
        credentials: "include",
        keepalive: true,
        signal: controller.signal,
        headers: {
          "Content-Type": "application/json",
          ...(token ? { Authorization: `Bearer ${token}` } : {}),
        },
        body: JSON.stringify({}),
      })
        .catch((e) => console.warn("Logout notification failed:", e))
        .finally(() => {
          clearTimeout(timeout);
          finishRedirect();
        });
      return;
    }

    finishRedirect();
  }, []);

  return (
    <AuthContext.Provider
      value={{
        user,
        accessToken,
        isAuthenticated: Boolean(accessToken),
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
