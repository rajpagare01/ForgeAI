"use client";

import React from "react";
import { Shield } from "lucide-react";
import { SecuritySettingsPanel } from "@/components/security/SecuritySettingsPanel";

export default function SecuritySettingsPage() {
  return (
    <div className="space-y-5">
      <div className="border-b border-[#1C1C21] pb-4">
        <div className="flex items-center gap-2">
          <Shield className="h-4 w-4 text-zinc-300" />
          <h1 className="text-lg font-semibold tracking-tight text-zinc-100">Security, IAM &amp; Governance</h1>
        </div>
        <p className="text-xs text-zinc-400 mt-1">
          Configure TOTP two-factor authentication, manage device sessions, rotate scoped API keys, and enforce SSO &amp; GDPR controls.
        </p>
      </div>
      <SecuritySettingsPanel />
    </div>
  );
}
