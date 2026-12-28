"use client";

import React, { useEffect, useRef, useState } from "react";
import Link from "next/link";
import { useRouter, usePathname } from "next/navigation";
import { useAuth } from "@/lib/auth-context";
import { useTenant } from "@/lib/tenant-context";
import { apiClient, formatUserError } from "@/lib/api-client";
import { subscribeGatewayHealth } from "@/lib/gateway-health";
import { NotificationCenter } from "@/components/notifications/NotificationCenter";
import { useToast } from "@/components/ui/toast";
import {
  Search,
  LogOut,
  CheckCircle2,
  Unlink,
  ExternalLink,
  AlertCircle,
  ShieldCheck,
  ChevronRight,
  User as UserIcon,
  Users,
  Menu,
  Command,
} from "lucide-react";

const GitHubIcon: React.FC<{ className?: string }> = ({ className = "h-3.5 w-3.5" }) => (
  <svg className={`${className} fill-current`} viewBox="0 0 24 24" aria-hidden="true">
    <path
      fillRule="evenodd"
      clipRule="evenodd"
      d="M12 2C6.477 2 2 6.484 2 12.017c0 4.425 2.865 8.18 6.839 9.504.5.092.682-.217.682-.483 0-.237-.008-.868-.013-1.703-2.782.605-3.369-1.343-3.369-1.343-.454-1.158-1.11-1.466-1.11-1.466-.908-.62.069-.608.069-.608 1.003.07 1.53 1.032 1.53 1.032.892 1.53 2.341 1.088 2.91.832.092-.647.35-1.088.636-1.338-2.22-.253-4.555-1.113-4.555-4.951 0-1.093.39-1.988 1.029-2.688-.103-.253-.446-1.272.098-2.65 0 0 .84-.27 2.75 1.026A9.564 9.564 0 0112 6.844c.85.004 1.705.115 2.504.337 1.909-1.296 2.747-1.027 2.747-1.027.546 1.379.202 2.398.1 2.651.64.7 1.028 1.595 1.028 2.688 0 3.848-2.339 4.695-4.566 4.943.359.309.678.92.678 1.855 0 1.338-.012 2.419-.012 2.747 0 .268.18.58.688.482A10.019 10.019 0 0022 12.017C22 6.484 17.522 2 12 2z"
    />
  </svg>
);

interface TopNavProps {
  onOpenMobileMenu?: () => void;
  sidebarCollapsed?: boolean;
  onToggleSidebarCollapse?: () => void;
}

export const TopNav: React.FC<TopNavProps> = ({
  onOpenMobileMenu,
}) => {
  const router = useRouter();
  const pathname = usePathname();
  const { user, logout, githubStatus, disconnectGitHubAccount, fetchGitHubStatus } = useAuth();
  const { isPersonalWorkspace, currentOrg, activeWorkspace } = useTenant();
  const toast = useToast();
  const [gatewayOnline, setGatewayOnline] = useState<boolean | null>(null);
  const [userMenuOpen, setUserMenuOpen] = useState(false);
  const userMenuRef = useRef<HTMLDivElement>(null);
  const [searchQuery, setSearchQuery] = useState("");
  const searchInputRef = useRef<HTMLInputElement>(null);
  const [disconnecting, setDisconnecting] = useState(false);
  const [connecting, setConnecting] = useState(false);
  const [actionError, setActionError] = useState<string | null>(null);

  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      const target = e.target as HTMLElement | null;
      const tag = target?.tagName;
      const isInput =
        tag === "INPUT" ||
        tag === "TEXTAREA" ||
        tag === "SELECT" ||
        Boolean(target?.isContentEditable);
      if (e.key === "/" && !isInput) {
        e.preventDefault();
        searchInputRef.current?.focus();
      } else if (e.key === "Escape" && document.activeElement === searchInputRef.current) {
        searchInputRef.current?.blur();
      }
    };
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, []);

  useEffect(() => {
    if (!userMenuOpen) return;
    const handleOutsideClick = (e: MouseEvent) => {
      const target = e.target as Node;
      if (userMenuRef.current && !userMenuRef.current.contains(target)) {
        setUserMenuOpen(false);
      }
    };
    const handleEsc = (e: KeyboardEvent) => {
      if (e.key === "Escape") {
        setUserMenuOpen(false);
      }
    };
    document.addEventListener("mousedown", handleOutsideClick);
    document.addEventListener("keydown", handleEsc);
    return () => {
      document.removeEventListener("mousedown", handleOutsideClick);
      document.removeEventListener("keydown", handleEsc);
    };
  }, [userMenuOpen]);

  useEffect(() => {
    const gatewayBase = apiClient.getBaseUrl();
    return subscribeGatewayHealth(gatewayBase, (online) => {
      setGatewayOnline(online);
    });
  }, []);

  const handleConnectGitHub = async () => {
    setActionError(null);
    setConnecting(true);
    try {
      const callbackUri = `${window.location.origin}/auth/github/callback`;
      const res = await apiClient.get<{ authorizationUrl: string; state: string }>(
        `/api/v1/auth/github/start?redirectUri=${encodeURIComponent(callbackUri)}`
      );
      if (res?.authorizationUrl) {
        sessionStorage.setItem("forgeai_github_oauth_action", "link");
        window.location.href = res.authorizationUrl;
      } else {
        const msg = "Unable to start GitHub linking session.";
        setActionError(msg);
        toast.error(msg);
        setConnecting(false);
      }
    } catch (err: unknown) {
      setConnecting(false);
      const msg = formatUserError(err, "Failed to start GitHub linking.");
      setActionError(msg);
      toast.error(msg);
    }
  };

  const handleDisconnectGitHub = async () => {
    setActionError(null);
    setDisconnecting(true);
    try {
      await disconnectGitHubAccount();
      await fetchGitHubStatus();
      setUserMenuOpen(false);
      toast.success("GitHub account disconnected.");
    } catch (err: unknown) {
      const msg = formatUserError(err, "Failed to disconnect GitHub account.");
      setActionError(msg);
      toast.error(msg);
    } finally {
      setDisconnecting(false);
    }
  };

  const isGitHubLinked = Boolean(githubStatus?.linked && githubStatus?.identity);
  const githubIdentity = githubStatus?.identity;

  const sectionTitle = (() => {
    if (pathname === "/") return "Overview";
    if (pathname.startsWith("/projects")) return "Projects & Issues";
    if (pathname.startsWith("/repositories")) return "Repositories";
    if (pathname.startsWith("/test-runs")) return "Test Runs";
    if (pathname.startsWith("/ai-insights")) return "PR & Code Intelligence";
    if (pathname.startsWith("/traceability")) return "Traceability Graph";
    if (pathname.startsWith("/operations")) return "Operations & Outbox";
    if (pathname.startsWith("/settings/organization")) return "Team & Organization";
    if (pathname.startsWith("/settings/profile")) return "Profile & Account";
    if (pathname.startsWith("/settings/security")) return "Security & IAM";
    return "Dashboard";
  })();

  const workspaceLabel = isPersonalWorkspace
    ? "Personal"
    : currentOrg?.name || "Organization";

  return (
    <header className="sticky top-0 z-30 flex h-12 w-full items-center justify-between gap-2 border-b border-[#1C1C21] bg-[#09090B]/90 px-3 sm:px-6 backdrop-blur-md">
      {/* Left: Mobile drawer button + Dynamic Breadcrumb Bar */}
      <div className="flex items-center gap-2 text-xs min-w-0">
        {onOpenMobileMenu && (
          <button
            type="button"
            onClick={onOpenMobileMenu}
            aria-label="Open navigation menu"
            className="lg:hidden flex h-8 w-8 shrink-0 items-center justify-center rounded-md border border-[#26262C] bg-[#0E0E11] text-zinc-300 hover:bg-[#141418] hover:text-white focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-zinc-400 cursor-pointer"
          >
            <Menu className="h-4 w-4" />
          </button>
        )}
        <span className="hidden sm:inline-flex font-mono text-[11px] px-1.5 py-0.5 rounded border border-[#26262C] bg-[#141418] text-zinc-300 max-w-[140px] truncate">
          {workspaceLabel}
        </span>
        <ChevronRight className="hidden sm:block h-3.5 w-3.5 text-zinc-500 shrink-0" />
        <span className="font-medium text-zinc-100 truncate">{sectionTitle}</span>
      </div>

      {/* Right: Search, Command Palette (mobile), Gateway Pill, GitHub Chip, Notifications, User */}
      <div className="flex items-center gap-2 shrink-0">
        {/* Desktop Search Bar */}
        <form
          onSubmit={(e) => {
            e.preventDefault();
            if (searchQuery.trim()) {
              router.push(`/projects?q=${encodeURIComponent(searchQuery.trim())}`);
            }
          }}
          className="relative hidden md:block w-52 xl:w-64"
        >
          <Search
            className="absolute left-2.5 top-1/2 -translate-y-1/2 h-3.5 w-3.5 text-zinc-400 pointer-events-none"
            aria-hidden="true"
          />
          <input
            ref={searchInputRef}
            type="text"
            value={searchQuery}
            onChange={(e) => setSearchQuery(e.target.value)}
            placeholder="Search tasks, PRs, SHAs..."
            className="h-7 w-full rounded-md border border-[#26262C] bg-[#0E0E11] pl-8 pr-7 text-xs text-zinc-100 placeholder-zinc-400/70 focus:border-zinc-400 focus:outline-none focus-visible:ring-1 focus-visible:ring-zinc-400 transition-colors"
            aria-label="Search tasks, PRs, requirements"
          />
          <kbd className="absolute right-2 top-1/2 -translate-y-1/2 font-mono text-[10px] text-zinc-400 border border-zinc-700 rounded px-1 bg-[#09090B]">
            /
          </kbd>
        </form>

        {/* Compact Search Trigger on Mobile */}
        <button
          type="button"
          onClick={() => window.dispatchEvent(new Event("forgeai:open-command-palette"))}
          aria-label="Open command search"
          className="md:hidden flex h-8 w-8 items-center justify-center rounded-md border border-[#26262C] bg-[#0E0E11] text-zinc-300 hover:bg-[#141418] hover:text-white focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-zinc-400 cursor-pointer"
        >
          <Command className="h-3.5 w-3.5" />
        </button>

        {/* Gateway Health Pill */}
        <div
          className="hidden xl:flex h-7 items-center gap-1.5 px-2.5 rounded-md border border-[#1C1C21] bg-[#0E0E11] font-mono text-[11px]"
          title="API Gateway connectivity status"
        >
          <span
            className={`inline-block h-1.5 w-1.5 rounded-full ${
              gatewayOnline === true
                ? "bg-emerald-400"
                : gatewayOnline === false
                  ? "bg-rose-400"
                  : "bg-amber-400 animate-pulse"
            }`}
          />
          <span className="text-zinc-400">Gateway:</span>
          <span
            className={
              gatewayOnline === true
                ? "text-emerald-300 font-medium"
                : gatewayOnline === false
                  ? "text-rose-300 font-medium"
                  : "text-amber-300 font-medium"
            }
          >
            {gatewayOnline === true ? "ONLINE" : gatewayOnline === false ? "OFFLINE" : "CHECKING"}
          </span>
        </div>

        {/* GitHub Connection Chip */}
        {isGitHubLinked ? (
          <div
            className="hidden sm:flex h-7 items-center gap-1.5 px-2 rounded-md border border-[#26262C] bg-[#0E0E11] text-[11px] text-zinc-200"
            title={`Connected GitHub Account: @${githubIdentity?.githubLogin}`}
          >
            {githubIdentity?.avatarUrl ? (
              <img
                src={githubIdentity.avatarUrl}
                alt={githubIdentity.githubLogin}
                className="h-3.5 w-3.5 rounded-full border border-zinc-700 object-cover"
              />
            ) : (
              <GitHubIcon className="h-3.5 w-3.5 text-zinc-300" />
            )}
            <span className="font-mono text-zinc-200">@{githubIdentity?.githubLogin}</span>
            <span className="h-1.5 w-1.5 rounded-full bg-emerald-400" />
          </div>
        ) : (
          <button
            type="button"
            onClick={() => void handleConnectGitHub()}
            disabled={connecting}
            className="hidden sm:flex h-7 items-center gap-1.5 px-2 rounded-md border border-zinc-700 bg-[#141418] hover:bg-[#1C1C22] text-[11px] font-medium text-zinc-200 transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-zinc-400 disabled:opacity-60 cursor-pointer"
            title="Connect your GitHub account"
          >
            <GitHubIcon className="h-3.5 w-3.5 text-zinc-300" />
            <span>{connecting ? "Connecting..." : "Connect GitHub"}</span>
          </button>
        )}

        {/* Federated Notifications Hub */}
        <NotificationCenter workspaceKey={currentOrg?.id || activeWorkspace?.id || user?.id || "default"} />

        {/* User Profile Menu */}
        <div ref={userMenuRef} className="relative">
          <button
            type="button"
            aria-label="Open account menu"
            aria-expanded={userMenuOpen}
            aria-haspopup="menu"
            onClick={() => {
              setUserMenuOpen((prev) => !prev);
              setActionError(null);
            }}
            className="flex h-8 sm:h-7 items-center gap-1.5 rounded-md border border-[#26262C] bg-[#0E0E11] px-1.5 hover:bg-[#141418] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-zinc-400 transition-colors cursor-pointer"
          >
            {isGitHubLinked && githubIdentity?.avatarUrl ? (
              <img
                src={githubIdentity.avatarUrl}
                alt={githubIdentity.githubLogin}
                className="h-4 w-4 rounded-full border border-zinc-700 object-cover"
              />
            ) : (
              <div className="flex h-4 w-4 items-center justify-center rounded bg-zinc-800 text-[10px] font-semibold text-zinc-100">
                {user?.fullName?.charAt(0) || user?.email?.charAt(0)?.toUpperCase() || "U"}
              </div>
            )}
            <span className="hidden lg:inline text-[11px] font-medium text-zinc-200 max-w-[96px] truncate">
              {user?.fullName || (user?.email ? user.email.split("@")[0] : "User")}
            </span>
          </button>

          {userMenuOpen && (
            <div
              role="menu"
              className="absolute right-0 mt-1.5 w-64 max-w-[calc(100vw-1.5rem)] rounded-lg border border-[#26262C] bg-[#0E0E11] p-2 shadow-2xl z-50"
            >
              {/* Header Profile Details */}
              <div className="px-2.5 py-1.5 border-b border-[#1C1C21]">
                <p className="text-xs font-semibold text-zinc-100 truncate">{user?.fullName}</p>
                <p className="text-[11px] text-zinc-400 truncate font-mono">{user?.email}</p>
              </div>

              {/* GitHub Identity Card */}
              <div className="px-2.5 py-2 border-b border-[#1C1C21]">
                <div className="flex items-center justify-between text-xs mb-1.5">
                  <span className="font-medium text-zinc-200 flex items-center gap-1.5 text-[11px]">
                    <GitHubIcon className="h-3 w-3 text-zinc-300" />
                    GitHub Account
                  </span>
                  {isGitHubLinked && (
                    <span className="flex items-center gap-1 text-[10px] text-emerald-300 font-mono">
                      <CheckCircle2 className="h-3 w-3" />
                      Linked
                    </span>
                  )}
                </div>

                {isGitHubLinked ? (
                  <div className="space-y-1.5">
                    <div className="flex items-center justify-between text-[11px] bg-[#141418] p-1.5 rounded-md border border-[#1C1C21]">
                      <div className="flex items-center gap-1.5 truncate">
                        {githubIdentity?.avatarUrl && (
                          <img
                            src={githubIdentity.avatarUrl}
                            alt={githubIdentity.githubLogin}
                            className="h-4 w-4 rounded-full object-cover shrink-0"
                          />
                        )}
                        <span className="font-mono text-zinc-200 truncate text-[11px]">
                          @{githubIdentity?.githubLogin}
                        </span>
                      </div>
                      {githubIdentity?.profileUrl && (
                        <a
                          href={githubIdentity.profileUrl}
                          target="_blank"
                          rel="noopener noreferrer"
                          className="text-zinc-400 hover:text-zinc-100 p-0.5 rounded focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-zinc-400"
                          aria-label="Open GitHub Profile"
                          title="Open GitHub Profile"
                        >
                          <ExternalLink className="h-3 w-3" />
                        </a>
                      )}
                    </div>

                    <button
                      type="button"
                      onClick={() => void handleDisconnectGitHub()}
                      disabled={disconnecting}
                      className="flex w-full items-center justify-center gap-1.5 rounded-md border border-[#26262C] hover:border-rose-500/40 bg-[#141418] hover:bg-rose-950/30 py-1 text-[11px] font-medium text-zinc-200 hover:text-rose-200 transition-colors disabled:opacity-60 cursor-pointer"
                    >
                      <Unlink className="h-3 w-3" />
                      {disconnecting ? "Disconnecting..." : "Disconnect GitHub"}
                    </button>
                  </div>
                ) : (
                  <div className="space-y-1.5">
                    <p className="text-[11px] text-zinc-400">
                      Link your GitHub account to sync repositories and inspect PRs.
                    </p>
                    <button
                      type="button"
                      onClick={() => void handleConnectGitHub()}
                      disabled={connecting}
                      className="flex w-full items-center justify-center gap-1.5 rounded-md border border-zinc-700 bg-zinc-100 hover:bg-white py-1 text-[11px] font-medium text-zinc-950 transition-colors disabled:opacity-60 cursor-pointer"
                    >
                      <GitHubIcon className="h-3 w-3 text-zinc-950" />
                      {connecting ? "Connecting..." : "Connect GitHub"}
                    </button>
                  </div>
                )}

                {actionError && (
                  <div
                    role="alert"
                    className="mt-1.5 flex items-start gap-1.5 p-1.5 rounded-md bg-rose-950/40 border border-rose-500/35 text-[10px] text-rose-200"
                  >
                    <AlertCircle className="h-3 w-3 text-rose-400 shrink-0 mt-0.5" />
                    <span>{actionError}</span>
                  </div>
                )}
              </div>

              {/* Account Links & Sign Out */}
              <div className="pt-1 space-y-0.5">
                <Link
                  href="/settings/profile"
                  role="menuitem"
                  onClick={() => setUserMenuOpen(false)}
                  className="flex w-full items-center gap-1.5 rounded-md px-2 py-1.5 text-left text-xs text-zinc-200 hover:bg-[#141418] focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-zinc-400 transition-colors font-medium"
                >
                  <UserIcon className="h-3.5 w-3.5 text-zinc-400" />
                  Profile &amp; Account
                </Link>
                <Link
                  href="/settings/organization"
                  role="menuitem"
                  onClick={() => setUserMenuOpen(false)}
                  className="flex w-full items-center gap-1.5 rounded-md px-2 py-1.5 text-left text-xs text-zinc-200 hover:bg-[#141418] focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-zinc-400 transition-colors font-medium"
                >
                  <Users className="h-3.5 w-3.5 text-zinc-400" />
                  Team &amp; Organization
                </Link>
                <Link
                  href="/settings/security"
                  role="menuitem"
                  onClick={() => setUserMenuOpen(false)}
                  className="flex w-full items-center gap-1.5 rounded-md px-2 py-1.5 text-left text-xs text-zinc-200 hover:bg-[#141418] focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-zinc-400 transition-colors font-medium"
                >
                  <ShieldCheck className="h-3.5 w-3.5 text-zinc-400" />
                  Security, MFA &amp; API Keys
                </Link>
                <button
                  type="button"
                  role="menuitem"
                  onClick={logout}
                  className="flex w-full items-center gap-1.5 rounded-md px-2 py-1.5 text-left text-xs text-rose-300 hover:bg-rose-500/15 focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-rose-400 transition-colors font-medium cursor-pointer"
                >
                  <LogOut className="h-3.5 w-3.5" />
                  Sign Out
                </button>
              </div>
            </div>
          )}
        </div>
      </div>
    </header>
  );
};
