"use client";

import React, { Suspense, useCallback, useEffect, useState } from "react";
import { Sidebar } from "./Sidebar";
import { TopNav } from "./TopNav";

const COLLAPSE_STORAGE_KEY = "forgeai_sidebar_collapsed";

export const DashboardShell: React.FC<{ children: React.ReactNode }> = ({ children }) => {
  const [sidebarCollapsed, setSidebarCollapsed] = useState(false);
  const [mobileMenuOpen, setMobileMenuOpen] = useState(false);

  useEffect(() => {
    try {
      const saved = localStorage.getItem(COLLAPSE_STORAGE_KEY);
      if (saved === "true") {
        setSidebarCollapsed(true);
      }
    } catch {
      // ignore storage restrictions
    }
  }, []);

  const toggleCollapse = useCallback(() => {
    setSidebarCollapsed((prev) => {
      const next = !prev;
      try {
        localStorage.setItem(COLLAPSE_STORAGE_KEY, String(next));
      } catch {
        // ignore storage restrictions
      }
      return next;
    });
  }, []);

  useEffect(() => {
    if (!mobileMenuOpen) return;
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === "Escape") {
        setMobileMenuOpen(false);
      }
    };
    const prevOverflow = document.body.style.overflow;
    document.body.style.overflow = "hidden";
    document.addEventListener("keydown", onKeyDown);
    return () => {
      document.body.style.overflow = prevOverflow;
      document.removeEventListener("keydown", onKeyDown);
    };
  }, [mobileMenuOpen]);

  return (
    <div className="min-h-screen bg-[#09090B] text-zinc-100 flex antialiased selection:bg-zinc-800 selection:text-zinc-100 overflow-x-clip">
      <Suspense
        fallback={
          <div
            className={`hidden lg:block fixed inset-y-0 left-0 bg-[#09090B] border-r border-[#1C1C21] ${
              sidebarCollapsed ? "w-14" : "w-56"
            }`}
          />
        }
      >
        <Sidebar
          collapsed={sidebarCollapsed}
          onToggleCollapse={toggleCollapse}
          mobileOpen={mobileMenuOpen}
          onCloseMobile={() => setMobileMenuOpen(false)}
        />
      </Suspense>

      {/* Main Content Area */}
      <div
        className={`flex-1 flex flex-col min-w-0 transition-[padding] duration-200 ease-out pl-0 ${
          sidebarCollapsed ? "lg:pl-14" : "lg:pl-56"
        }`}
      >
        <Suspense fallback={<div className="h-12 border-b border-[#1C1C21] bg-[#09090B]/85" />}>
          <TopNav
            onOpenMobileMenu={() => setMobileMenuOpen(true)}
            sidebarCollapsed={sidebarCollapsed}
            onToggleSidebarCollapse={toggleCollapse}
          />
        </Suspense>
        <main className="flex-1 px-4 py-4 sm:px-6 sm:py-5 max-w-[1440px] mx-auto w-full min-w-0">
          {children}
        </main>
      </div>
    </div>
  );
};
