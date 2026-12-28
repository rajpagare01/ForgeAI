"use client";

import React, { Suspense, useEffect, useState } from "react";
import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { useAuth } from "@/lib/auth-context";
import { apiClient } from "@/lib/api-client";
import { GitHubAppConfig } from "@/types";
import { ArrowRight, Lock, Mail, User, Building2, AlertCircle } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";

function resolveSafeRedirect(raw: string | null): string {
  if (!raw) return "/";
  const trimmed = raw.trim();
  if (!trimmed.startsWith("/") || trimmed.startsWith("//")) return "/";
  return trimmed;
}

function RegisterFormContent() {
  const fullNameId = React.useId();
  const orgNameId = React.useId();
  const emailId = React.useId();
  const passwordId = React.useId();
  const router = useRouter();
  const searchParams = useSearchParams();
  const redirectTarget = resolveSafeRedirect(searchParams.get("redirect"));
  const { register } = useAuth();
  const [fullName, setFullName] = useState("");
  const [email, setEmail] = useState("");
  const [orgName, setOrgName] = useState("");
  const [password, setPassword] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);
  const [githubLoading, setGithubLoading] = useState(false);
  const [githubConfigured, setGithubConfigured] = useState(false);

  useEffect(() => {
    let active = true;
    apiClient
      .getGitHubAuthConfig<GitHubAppConfig>()
      .then((cfg) => {
        if (active) setGithubConfigured(Boolean(cfg?.configured));
      })
      .catch(() => {
        if (active) setGithubConfigured(false);
      });
    return () => {
      active = false;
    };
  }, []);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    setLoading(true);
    try {
      await register(fullName, email, password, orgName);
      router.push(redirectTarget);
    } catch (err: unknown) {
      if (err instanceof Error) {
        setError(err.message);
      } else {
        setError("Failed to create account");
      }
    } finally {
      setLoading(false);
    }
  };

  const handleGitHubSignUp = async () => {
    setError(null);
    setGithubLoading(true);
    try {
      const callbackUri = `${window.location.origin}/auth/github/callback`;
      const res = await apiClient.get<{ authorizationUrl: string; state: string }>(
        `/api/v1/auth/github/start?redirectUri=${encodeURIComponent(callbackUri)}`,
        { skipAuth: true }
      );
      if (res?.authorizationUrl) {
        if (typeof window !== "undefined") {
          sessionStorage.setItem("forgeai_github_oauth_action", "login");
          if (redirectTarget !== "/") {
            sessionStorage.setItem("forgeai_post_login_redirect", redirectTarget);
          }
          localStorage.removeItem("forgeai_access_token");
        }
        window.location.href = res.authorizationUrl;
      } else {
        setError("Unable to initialize GitHub authorization session.");
        setGithubLoading(false);
      }
    } catch (err: any) {
      setGithubLoading(false);
      setError(err?.message || "GitHub sign-up is currently unavailable.");
    }
  };

  const loginHref =
    redirectTarget !== "/"
      ? `/login?redirect=${encodeURIComponent(redirectTarget)}`
      : "/login";

  return (
    <div className="relative min-h-screen flex items-center justify-center p-4 bg-[#09090B]">
      <div className="relative w-full max-w-sm rounded-lg border border-[#1C1C21] bg-[#0E0E11] p-6 shadow-2xl before:absolute before:inset-x-0 before:top-0 before:h-px before:bg-white/[0.06]">
        <div className="flex flex-col items-center text-center space-y-2 mb-6">
          <div className="flex h-9 w-9 items-center justify-center rounded-md bg-[#141418] border border-[#26262C] text-zinc-100 font-mono text-sm font-semibold tracking-wider">
            F
          </div>
          <h1 className="text-lg font-semibold tracking-tight text-zinc-100">
            Create Enterprise Account
          </h1>
          <p className="text-xs text-zinc-400 max-w-xs">
            Start governing requirements, GitHub pull requests, and CI blast radius.
          </p>
        </div>

        {error && (
          <div className="mb-4 flex items-center gap-2 rounded-md border border-rose-900/60 bg-rose-950/20 p-2.5 text-xs text-rose-300">
            <AlertCircle className="h-4 w-4 shrink-0 text-rose-400" />
            <span>{error}</span>
          </div>
        )}

        {githubConfigured && (
          <div className="space-y-3 mb-4">
            <button
              type="button"
              onClick={handleGitHubSignUp}
              disabled={githubLoading || loading}
              className="flex w-full items-center justify-center gap-2 rounded-md border border-[#26262C] bg-[#141418] hover:bg-[#1C1C21] px-3 py-2 text-xs font-medium text-zinc-100 transition-colors focus:outline-none disabled:opacity-60 disabled:cursor-not-allowed cursor-pointer"
            >
              <svg className="h-4 w-4 fill-current text-zinc-200" viewBox="0 0 24 24">
                <path fillRule="evenodd" clipRule="evenodd" d="M12 2C6.477 2 2 6.484 2 12.017c0 4.425 2.865 8.18 6.839 9.504.5.092.682-.217.682-.483 0-.237-.008-.868-.013-1.703-2.782.605-3.369-1.343-3.369-1.343-.454-1.158-1.11-1.466-1.11-1.466-.908-.62.069-.608.069-.608 1.003.07 1.53 1.032 1.53 1.032.892 1.53 2.341 1.088 2.91.832.092-.647.35-1.088.636-1.338-2.22-.253-4.555-1.113-4.555-4.951 0-1.093.39-1.988 1.029-2.688-.103-.253-.446-1.272.098-2.65 0 0 .84-.27 2.75 1.026A9.564 9.564 0 0112 6.844c.85.004 1.705.115 2.504.337 1.909-1.296 2.747-1.027 2.747-1.027.546 1.379.202 2.398.1 2.651.64.7 1.028 1.595 1.028 2.688 0 3.848-2.339 4.695-4.566 4.943.359.309.678.92.678 1.855 0 1.338-.012 2.419-.012 2.747 0 .268.18.58.688.482A10.019 10.019 0 0022 12.017C22 6.484 17.522 2 12 2z" />
              </svg>
              {githubLoading ? "Connecting to GitHub..." : "Continue with GitHub"}
            </button>
            <div className="relative my-3 flex items-center justify-center">
              <div className="absolute inset-0 flex items-center">
                <div className="w-full border-t border-[#1C1C21]" />
              </div>
              <span className="relative bg-[#0E0E11] px-2 text-[10px] font-medium text-zinc-500 uppercase tracking-wider">
                Or register with email
              </span>
            </div>
          </div>
        )}

        <form onSubmit={handleSubmit} className="space-y-3">
          <div className="space-y-1">
            <label htmlFor={fullNameId} className="text-xs font-medium text-zinc-200">
              Full Name
            </label>
            <Input
              id={fullNameId}
              type="text"
              autoComplete="name"
              placeholder="e.g. Jane Doe"
              value={fullName}
              onChange={(e) => setFullName(e.target.value)}
              icon={<User className="h-3.5 w-3.5" />}
              required
            />
          </div>

          <div className="space-y-1">
            <label htmlFor={orgNameId} className="text-xs font-medium text-zinc-200">
              Company / Organization Name
            </label>
            <Input
              id={orgNameId}
              type="text"
              autoComplete="organization"
              placeholder="e.g. Acme Corp"
              value={orgName}
              onChange={(e) => setOrgName(e.target.value)}
              icon={<Building2 className="h-3.5 w-3.5" />}
              required
            />
          </div>

          <div className="space-y-1">
            <label htmlFor={emailId} className="text-xs font-medium text-zinc-200">
              Work Email
            </label>
            <Input
              id={emailId}
              type="email"
              autoComplete="email"
              placeholder="name@company.com"
              value={email}
              onChange={(e) => setEmail(e.target.value)}
              icon={<Mail className="h-3.5 w-3.5" />}
              required
            />
          </div>

          <div className="space-y-1">
            <label htmlFor={passwordId} className="text-xs font-medium text-zinc-200">
              Password
            </label>
            <Input
              id={passwordId}
              type="password"
              autoComplete="new-password"
              placeholder="••••••••••••"
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              icon={<Lock className="h-3.5 w-3.5" />}
              required
            />
          </div>

          <Button
            type="submit"
            className="w-full h-8 text-xs font-medium bg-zinc-100 hover:bg-zinc-200 text-zinc-900 mt-1"
            disabled={loading || githubLoading}
          >
            {loading ? "Creating..." : "Initialize Workspace"}
            {!loading && <ArrowRight className="ml-1.5 h-3.5 w-3.5" />}
          </Button>
        </form>

        <div className="mt-5 text-center text-xs text-zinc-500">
          Already registered?{" "}
          <Link
            href={loginHref}
            className="font-medium text-zinc-300 hover:text-white underline"
          >
            Sign in
          </Link>
        </div>
      </div>
    </div>
  );
}

export default function RegisterPage() {
  return (
    <Suspense
      fallback={
        <div className="min-h-screen flex items-center justify-center bg-[#09090B] text-xs font-mono text-zinc-500">
          Loading registration...
        </div>
      }
    >
      <RegisterFormContent />
    </Suspense>
  );
}
