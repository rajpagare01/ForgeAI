"use client";

import React, { useEffect, useState } from "react";
import Link from "next/link";
import { usePathname } from "next/navigation";
import {
  LayoutDashboard,
  FolderGit2,
  GitPullRequest,
  CheckCircle2,
  Sparkles,
  Layers,
  Activity,
  ShieldCheck,
  Users,
  PanelLeftClose,
  PanelLeftOpen,
  X,
} from "lucide-react";
import { OrgSwitcher } from "./OrgSwitcher";
import { apiClient } from "@/lib/api-client";
import { subscribeGatewayHealth } from "@/lib/gateway-health";

interface NavItem {
  name: string;
  href: string;
  icon: React.ComponentType<{ className?: string }>;
}

const workspaceNavItems: NavItem[] = [
  { name: "Overview", href: "/", icon: LayoutDashboard },
  { name: "Projects & Issues", href: "/projects", icon: FolderGit2 },
  { name: "Repositories", href: "/repositories", icon: GitPullRequest },
  { name: "Test Runs", href: "/test-runs", icon: CheckCircle2 },
];

const intelligenceNavItems: NavItem[] = [
  { name: "PR & Code Intelligence", href: "/ai-insights", icon: Sparkles },
  { name: "Traceability Graph", href: "/traceability", icon: Layers },
  { name: "Operations & Outbox", href: "/operations", icon: Activity },
  { name: "Team & Org", href: "/settings/organization", icon: Users },
  { name: "Security & IAM", href: "/settings/security", icon: ShieldCheck },
];

interface SidebarProps {
  collapsed?: boolean;
  onToggleCollapse?: () => void;
  mobileOpen?: boolean;
  onCloseMobile?: () => void;
}

export const Sidebar: React.FC<SidebarProps> = ({
  collapsed = false,
  onToggleCollapse,
  mobileOpen = false,
  onCloseMobile,
}) => {
  const pathname = usePathname();
  const [gatewayStatus, setGatewayStatus] = useState<"checking" | "ok" | "down">("checking");

  useEffect(() => {
    const gatewayBase = apiClient.getBaseUrl();
    return subscribeGatewayHealth(gatewayBase, (online) => {
      setGatewayStatus(online ? "ok" : "down");
    });
  }, []);

  const isNavItemActive = (href: string) =>
    href === "/" ? pathname === "/" : pathname === href || pathname.startsWith(`${href}/`);

  const renderNavBody = (isMobileDrawer: boolean) => {
    const compact = !isMobileDrawer && collapsed;
    return (
      <>
        {/* Top Header: ForgeAI Mark + Version Pill + Collapse/Close */}
        <div
          className={`flex h-12 items-center border-b border-[#1C1C21] bg-[#09090B] shrink-0 ${
            compact ? "justify-center px-2" : "justify-between px-3"
          }`}
        >
          <Link
            href="/"
            onClick={isMobileDrawer ? onCloseMobile : undefined}
            className="flex items-center gap-2 rounded focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-zinc-400"
            title="ForgeAI Overview"
          >
            <div className="flex h-5 w-5 shrink-0 items-center justify-center rounded bg-zinc-100 text-zinc-950 font-bold text-[11px] tracking-tight shadow-xs">
              F
            </div>
            {!compact && (
              <span className="font-semibold text-xs tracking-tight text-zinc-100">ForgeAI</span>
            )}
          </Link>

          {!compact && (
            <div className="flex items-center gap-1.5">
              <span className="font-mono text-[10px] text-zinc-400 border border-[#22222A] bg-[#0E0E11] rounded px-1.5 py-0.5">
                v2.4
              </span>
              {isMobileDrawer ? (
                <button
                  type="button"
                  onClick={onCloseMobile}
                  aria-label="Close navigation menu"
                  className="rounded p-1 text-zinc-400 hover:bg-zinc-800 hover:text-zinc-100 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-zinc-400 cursor-pointer"
                >
                  <X className="h-4 w-4" />
                </button>
              ) : (
                onToggleCollapse && (
                  <button
                    type="button"
                    onClick={onToggleCollapse}
                    aria-label="Collapse sidebar"
                    title="Collapse sidebar"
                    className="rounded p-1 text-zinc-400 hover:bg-zinc-800 hover:text-zinc-100 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-zinc-400 cursor-pointer"
                  >
                    <PanelLeftClose className="h-3.5 w-3.5" />
                  </button>
                )
              )}
            </div>
          )}
        </div>

        {/* Workspace / Organization Switcher */}
        {!compact && (
          <div className="px-2.5 pt-2.5 pb-1 shrink-0">
            <OrgSwitcher />
          </div>
        )}

        {/* Navigation Groups */}
        <nav
          aria-label="Primary navigation"
          className={`flex-1 overflow-y-auto py-2.5 space-y-4 ${compact ? "px-1.5" : "px-2"}`}
        >
          {compact && onToggleCollapse && (
            <div className="flex justify-center pb-1">
              <button
                type="button"
                onClick={onToggleCollapse}
                aria-label="Expand sidebar"
                title="Expand sidebar"
                className="flex h-8 w-8 items-center justify-center rounded-md text-zinc-400 hover:bg-zinc-900 hover:text-zinc-100 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-zinc-400 cursor-pointer"
              >
                <PanelLeftOpen className="h-4 w-4" />
              </button>
            </div>
          )}

          {/* Group 1: Workspace */}
          <div className="space-y-0.5">
            {!compact && (
              <div className="px-2 pb-1.5 text-[10px] font-mono font-medium uppercase tracking-[0.08em] text-zinc-400">
                Workspace
              </div>
            )}
            {workspaceNavItems.map((item) => {
              const isActive = isNavItemActive(item.href);
              const Icon = item.icon;
              return (
                <Link
                  key={item.name}
                  href={item.href}
                  onClick={isMobileDrawer ? onCloseMobile : undefined}
                  title={compact ? item.name : undefined}
                  aria-label={item.name}
                  aria-current={isActive ? "page" : undefined}
                  className={`group flex items-center rounded-md text-[12px] font-medium transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-zinc-400 ${
                    compact ? "h-8 w-8 mx-auto justify-center" : "h-8 gap-2.5 px-2.5"
                  } ${
                    isActive
                      ? "bg-zinc-900 text-zinc-100 border border-zinc-700/80 shadow-xs"
                      : "text-zinc-300 border border-transparent hover:text-white hover:bg-zinc-900/60"
                  }`}
                >
                  <Icon
                    className={`h-3.5 w-3.5 shrink-0 transition-colors ${
                      isActive ? "text-zinc-100" : "text-zinc-400 group-hover:text-zinc-200"
                    }`}
                  />
                  {!compact && <span className="truncate">{item.name}</span>}
                </Link>
              );
            })}
          </div>

          {/* Group 2: Intelligence & Governance */}
          <div className="space-y-0.5 pt-2 border-t border-[#1C1C21]/70">
            {!compact && (
              <div className="px-2 pb-1.5 pt-1 text-[10px] font-mono font-medium uppercase tracking-[0.08em] text-zinc-400">
                Intelligence
              </div>
            )}
            {intelligenceNavItems.map((item) => {
              const isActive = isNavItemActive(item.href);
              const Icon = item.icon;
              return (
                <Link
                  key={item.name}
                  href={item.href}
                  onClick={isMobileDrawer ? onCloseMobile : undefined}
                  title={compact ? item.name : undefined}
                  aria-label={item.name}
                  aria-current={isActive ? "page" : undefined}
                  className={`group flex items-center rounded-md text-[12px] font-medium transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-zinc-400 ${
                    compact ? "h-8 w-8 mx-auto justify-center" : "h-8 gap-2.5 px-2.5"
                  } ${
                    isActive
                      ? "bg-zinc-900 text-zinc-100 border border-zinc-700/80 shadow-xs"
                      : "text-zinc-300 border border-transparent hover:text-white hover:bg-zinc-900/60"
                  }`}
                >
                  <Icon
                    className={`h-3.5 w-3.5 shrink-0 transition-colors ${
                      isActive ? "text-zinc-100" : "text-zinc-400 group-hover:text-zinc-200"
                    }`}
                  />
                  {!compact && <span className="truncate">{item.name}</span>}
                </Link>
              );
            })}
          </div>
        </nav>

        {/* Sidebar Footer: Gateway Status + Command Palette Trigger */}
        <div className="p-2.5 border-t border-[#1C1C21] bg-[#0B0B0E] shrink-0">
          {compact ? (
            <div className="flex flex-col items-center gap-2">
              <span
                className={`h-2 w-2 rounded-full ${
                  gatewayStatus === "ok"
                    ? "bg-emerald-400"
                    : gatewayStatus === "down"
                      ? "bg-rose-400"
                      : "bg-amber-400 animate-pulse"
                }`}
                title={`Gateway ${gatewayStatus.toUpperCase()}`}
              />
              <button
                type="button"
                onClick={() => window.dispatchEvent(new Event("forgeai:open-command-palette"))}
                className="font-mono text-[9px] text-zinc-300 border border-zinc-700 rounded px-1 py-0.5 bg-[#09090B] hover:text-white focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-zinc-400 cursor-pointer"
                aria-label="Open Command Palette"
                title="Open Command Palette (Ctrl/Cmd+K)"
              >
                ⌘K
              </button>
            </div>
          ) : (
            <div className="flex items-center justify-between text-[11px] font-mono text-zinc-300 px-1 py-0.5">
              <div className="flex items-center gap-1.5">
                <span
                  className={`h-1.5 w-1.5 rounded-full ${
                    gatewayStatus === "ok"
                      ? "bg-emerald-400"
                      : gatewayStatus === "down"
                        ? "bg-rose-400"
                        : "bg-amber-400 animate-pulse"
                  }`}
                />
                <span className="text-[10px] text-zinc-300">
                  Gateway {gatewayStatus.toUpperCase()}
                </span>
              </div>
              <button
                type="button"
                onClick={() => {
                  if (isMobileDrawer) onCloseMobile?.();
                  window.dispatchEvent(new Event("forgeai:open-command-palette"));
                }}
                className="font-mono text-[10px] text-zinc-300 border border-zinc-700 rounded px-1.5 py-0.5 bg-[#09090B] hover:text-white hover:border-zinc-500 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-zinc-400 cursor-pointer"
                aria-label="Open global command palette"
                title="Open Global Command Palette Search (Ctrl/Cmd+K)"
              >
                ⌘K
              </button>
            </div>
          )}
        </div>
      </>
    );
  };

  return (
    <>
      {/* Desktop Collapsible Sidebar */}
      <aside
        className={`hidden lg:flex fixed inset-y-0 left-0 z-40 flex-col border-r border-[#1C1C21] bg-[#09090B] select-none transition-[width] duration-200 ease-out ${
          collapsed ? "w-14" : "w-56"
        }`}
      >
        {renderNavBody(false)}
      </aside>

      {/* Mobile / Tablet Slide-Over Drawer */}
      {mobileOpen && (
        <div
          className="fixed inset-0 z-50 lg:hidden flex"
          role="dialog"
          aria-modal="true"
          aria-label="Navigation menu"
        >
          <div
            aria-hidden="true"
            className="fixed inset-0 bg-black/75 backdrop-blur-xs"
            onClick={onCloseMobile}
          />
          <aside className="relative z-10 flex w-64 max-w-[82vw] flex-col border-r border-[#26262C] bg-[#09090B] shadow-2xl">
            {renderNavBody(true)}
          </aside>
        </div>
      )}
    </>
  );
};
