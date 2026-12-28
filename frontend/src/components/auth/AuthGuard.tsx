"use client";

import React, { useEffect } from "react";
import { useRouter, usePathname, useSearchParams } from "next/navigation";
import { useAuth } from "@/lib/auth-context";
import { Loader2 } from "lucide-react";

const AuthGuardInner: React.FC<{ children: React.ReactNode }> = ({ children }) => {
  const { user, isLoading } = useAuth();
  const router = useRouter();
  const pathname = usePathname();
  const searchParams = useSearchParams();

  useEffect(() => {
    if (!isLoading && !user) {
      const qs = searchParams?.toString();
      const fullPath = `${pathname || "/"}${qs ? `?${qs}` : ""}`;
      if (fullPath && fullPath !== "/") {
        router.replace(`/login?redirect=${encodeURIComponent(fullPath)}`);
      } else {
        router.replace("/login");
      }
    }
  }, [isLoading, user, router, pathname, searchParams]);

  if (isLoading) {
    return (
      <div className="min-h-screen bg-[#09090B] flex flex-col items-center justify-center text-zinc-300 space-y-3 font-mono text-xs">
        <Loader2 className="h-5 w-5 animate-spin text-zinc-300" />
        <p>Authenticating ForgeAI session...</p>
      </div>
    );
  }

  if (!user) {
    return null;
  }

  return <>{children}</>;
};

export const AuthGuard: React.FC<{ children: React.ReactNode }> = ({ children }) => (
  <React.Suspense
    fallback={
      <div className="min-h-screen bg-[#09090B] flex flex-col items-center justify-center text-zinc-300 space-y-3 font-mono text-xs">
        <Loader2 className="h-5 w-5 animate-spin text-zinc-300" />
        <p>Authenticating ForgeAI session...</p>
      </div>
    }
  >
    <AuthGuardInner>{children}</AuthGuardInner>
  </React.Suspense>
);
