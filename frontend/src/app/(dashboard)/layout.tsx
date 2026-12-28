import React from "react";
import { AuthGuard } from "@/components/auth/AuthGuard";
import { CommandPalette } from "@/components/search/CommandPalette";
import { DashboardShell } from "@/components/navigation/DashboardShell";

export default function DashboardLayout({
  children,
}: {
  children: React.ReactNode;
}) {
  return (
    <AuthGuard>
      <CommandPalette />
      <DashboardShell>{children}</DashboardShell>
    </AuthGuard>
  );
}
