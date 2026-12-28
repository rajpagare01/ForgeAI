"use client";

import React, { Suspense, useEffect, useState } from "react";
import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { useAuth } from "@/lib/auth-context";
import { useTenant } from "@/lib/tenant-context";
import { apiClient, formatUserError } from "@/lib/api-client";
import { OrganizationMembershipRecord } from "@/types";
import { AlertCircle, ArrowRight, CheckCircle2, Loader2, MailCheck } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";

function AcceptInvitationContent() {
  const router = useRouter();
  const searchParams = useSearchParams();
  const initialToken = searchParams.get("token") || "";

  const { isAuthenticated, isLoading: isAuthLoading } = useAuth();
  const { refreshOrganizations, refreshWorkspaces, switchOrganization } = useTenant();

  const tokenId = React.useId();
  const [token, setToken] = useState(initialToken);
  const [submitting, setSubmitting] = useState(false);
  const [acceptedMembership, setAcceptedMembership] = useState<OrganizationMembershipRecord | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    setToken(initialToken);
  }, [initialToken]);

  const handleAccept = async (e?: React.FormEvent) => {
    e?.preventDefault();
    const cleaned = token.trim();
    if (!cleaned) {
      setError("Please provide a valid invitation token.");
      return;
    }
    setSubmitting(true);
    setError(null);
    try {
      const membership = await apiClient.acceptOrganizationInvitation<OrganizationMembershipRecord>(cleaned);
      setAcceptedMembership(membership);
      await Promise.all([refreshOrganizations(), refreshWorkspaces()]);
      if (membership?.organizationId) {
        switchOrganization(membership.organizationId);
      }
    } catch (err) {
      setError(formatUserError(err, "Could not accept invitation. The token may be invalid or expired."));
    } finally {
      setSubmitting(false);
    }
  };

  const loginRedirectUrl = `/login?redirect=${encodeURIComponent(
    token ? `/invitations/accept?token=${encodeURIComponent(token)}` : "/invitations/accept"
  )}`;

  if (isAuthLoading) {
    return (
      <div className="min-h-screen flex items-center justify-center bg-[#09090B] text-xs font-mono text-zinc-400">
        <Loader2 className="h-4 w-4 animate-spin mr-2" />
        Verifying session...
      </div>
    );
  }

  return (
    <div className="min-h-screen flex items-center justify-center p-4 bg-[#09090B]">
      <div className="w-full max-w-md rounded-lg border border-[#1C1C21] bg-[#0E0E11] p-6 shadow-2xl space-y-4">
        <div className="flex flex-col items-center text-center space-y-2">
          <div className="flex h-10 w-10 items-center justify-center rounded-md bg-[#141418] border border-[#26262C] text-zinc-200">
            <MailCheck className="h-5 w-5" />
          </div>
          <h1 className="text-lg font-semibold tracking-tight text-zinc-100">
            Organization Invitation
          </h1>
          <p className="text-xs text-zinc-400">
            Join an organization workspace on ForgeAI using your invitation token.
          </p>
        </div>

        {error && (
          <div className="flex items-center gap-2 rounded-md border border-rose-900/60 bg-rose-950/20 p-2.5 text-xs text-rose-300">
            <AlertCircle className="h-4 w-4 shrink-0 text-rose-400" />
            <span>{error}</span>
          </div>
        )}

        {acceptedMembership ? (
          <div className="space-y-4">
            <div className="flex items-start gap-2 rounded-md border border-emerald-900/60 bg-emerald-950/20 p-3 text-xs text-emerald-300">
              <CheckCircle2 className="h-4 w-4 shrink-0 text-emerald-400 mt-0.5" />
              <div>
                <div className="font-semibold">Invitation Accepted</div>
                <div className="text-[11px] text-emerald-200/80 mt-0.5 font-mono">
                  Organization ID: {acceptedMembership.organizationId} · Status: {acceptedMembership.status}
                </div>
              </div>
            </div>
            <Button
              size="sm"
              onClick={() => router.push("/settings/organization")}
              className="w-full h-8 text-xs bg-zinc-100 hover:bg-zinc-200 text-zinc-900 font-medium"
            >
              Open Organization Workspace
              <ArrowRight className="ml-1.5 h-3.5 w-3.5" />
            </Button>
          </div>
        ) : !isAuthenticated ? (
          <div className="space-y-3 rounded-md border border-[#26262C] bg-[#141418] p-4 text-center">
            <p className="text-xs text-zinc-300">
              Sign in with your invited email account to accept this organization invitation.
            </p>
            <Link
              href={loginRedirectUrl}
              className="flex h-8 w-full items-center justify-center gap-1.5 rounded-md bg-zinc-100 hover:bg-zinc-200 px-3 text-xs font-medium text-zinc-900 transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-zinc-400"
            >
              Sign In to Continue
              <ArrowRight className="h-3.5 w-3.5" />
            </Link>
          </div>
        ) : (
          <form onSubmit={handleAccept} className="space-y-3">
            <div className="space-y-1">
              <label htmlFor={tokenId} className="text-xs font-medium text-zinc-200">Invitation Token</label>
              <Input
                id={tokenId}
                value={token}
                onChange={(e) => setToken(e.target.value)}
                placeholder="Paste invitation token..."
                className="h-8 text-xs font-mono"
                required
              />
            </div>
            <Button
              type="submit"
              size="sm"
              disabled={submitting || !token.trim()}
              className="w-full h-8 text-xs bg-zinc-100 hover:bg-zinc-200 text-zinc-900 font-medium"
            >
              {submitting ? "Joining Organization..." : "Accept Invitation & Join Workspace"}
            </Button>
          </form>
        )}
      </div>
    </div>
  );
}

export default function AcceptInvitationPage() {
  return (
    <Suspense
      fallback={
        <div className="min-h-screen flex items-center justify-center bg-[#09090B] text-xs font-mono text-zinc-400">
          Loading invitation...
        </div>
      }
    >
      <AcceptInvitationContent />
    </Suspense>
  );
}
