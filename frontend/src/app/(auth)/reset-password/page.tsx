"use client";

import React, { Suspense, useState } from "react";
import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { Lock, KeyRound, CheckCircle2, AlertCircle, ArrowLeft } from "lucide-react";
import { apiClient, formatUserError } from "@/lib/api-client";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";

function ResetPasswordForm() {
  const tokenId = React.useId();
  const newPasswordId = React.useId();
  const confirmPasswordId = React.useId();
  const redirectTimerRef = React.useRef<ReturnType<typeof setTimeout> | null>(null);
  const router = useRouter();
  const params = useSearchParams();

  React.useEffect(() => {
    return () => {
      if (redirectTimerRef.current) clearTimeout(redirectTimerRef.current);
    };
  }, []);
  const [token, setToken] = useState(params.get("token") || "");
  const [newPassword, setNewPassword] = useState("");
  const [confirmPassword, setConfirmPassword] = useState("");
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [done, setDone] = useState(false);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    if (newPassword.length < 8) {
      setError("New password must be at least 8 characters long.");
      return;
    }
    if (newPassword !== confirmPassword) {
      setError("Passwords do not match.");
      return;
    }
    setSubmitting(true);
    try {
      await apiClient.post(
        "/api/v1/auth/reset-password",
        { token: token.trim(), newPassword },
        { skipAuth: true }
      );
      setDone(true);
      if (redirectTimerRef.current) clearTimeout(redirectTimerRef.current);
      redirectTimerRef.current = setTimeout(() => router.push("/login"), 1800);
    } catch (err) {
      setError(formatUserError(err, "Invalid or expired reset token."));
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div className="min-h-screen flex items-center justify-center p-4 bg-[#09090B]">
      <div className="w-full max-w-sm rounded-lg border border-[#1C1C21] bg-[#0E0E11] p-6 shadow-2xl space-y-4">
        <div className="text-center space-y-1.5">
          <div className="mx-auto flex h-9 w-9 items-center justify-center rounded-md bg-[#141418] border border-[#26262C] text-zinc-100 font-mono text-sm font-semibold">
            F
          </div>
          <h1 className="text-base font-semibold text-zinc-100">Set new password</h1>
          <p className="text-xs text-zinc-400">
            Submitting this form revokes all existing active sessions across devices.
          </p>
        </div>

        {error && (
          <div className="flex items-center gap-2 rounded-md border border-rose-900/60 bg-rose-950/20 p-2.5 text-xs text-rose-300">
            <AlertCircle className="h-4 w-4 shrink-0 text-rose-400" />
            <span>{error}</span>
          </div>
        )}

        {done ? (
          <div className="flex items-center gap-2 rounded-md border border-emerald-500/30 bg-emerald-950/20 p-3 text-xs text-emerald-300">
            <CheckCircle2 className="h-4 w-4 shrink-0 text-emerald-400" />
            <span>Password updated cleanly. Redirecting to Sign In...</span>
          </div>
        ) : (
          <form onSubmit={handleSubmit} className="space-y-3">
            <div className="space-y-1">
              <label htmlFor={tokenId} className="text-xs font-medium text-zinc-200">Reset Token</label>
              <Input
                id={tokenId}
                type="text"
                placeholder="Paste reset token"
                value={token}
                onChange={(e) => setToken(e.target.value)}
                icon={<KeyRound className="h-3.5 w-3.5" />}
                required
              />
            </div>
            <div className="space-y-1">
              <label htmlFor={newPasswordId} className="text-xs font-medium text-zinc-200">New Password</label>
              <Input
                id={newPasswordId}
                type="password"
                autoComplete="new-password"
                placeholder="Minimum 8 characters"
                value={newPassword}
                onChange={(e) => setNewPassword(e.target.value)}
                icon={<Lock className="h-3.5 w-3.5" />}
                required
              />
            </div>
            <div className="space-y-1">
              <label htmlFor={confirmPasswordId} className="text-xs font-medium text-zinc-200">Confirm New Password</label>
              <Input
                id={confirmPasswordId}
                type="password"
                autoComplete="new-password"
                placeholder="Repeat password"
                value={confirmPassword}
                onChange={(e) => setConfirmPassword(e.target.value)}
                icon={<Lock className="h-3.5 w-3.5" />}
                required
              />
            </div>
            <Button
              type="submit"
              disabled={submitting}
              className="w-full h-8 text-xs font-medium bg-zinc-100 hover:bg-zinc-200 text-zinc-900"
            >
              {submitting ? "Updating Password..." : "Reset Password & Revoke Sessions"}
            </Button>
          </form>
        )}

        <div className="pt-2 text-center">
          <Link href="/login" className="inline-flex items-center gap-1 text-xs text-zinc-400 hover:text-zinc-200">
            <ArrowLeft className="h-3 w-3" /> Back to Sign In
          </Link>
        </div>
      </div>
    </div>
  );
}

export default function ResetPasswordPage() {
  return (
    <Suspense fallback={<div className="min-h-screen bg-[#09090B]" />}>
      <ResetPasswordForm />
    </Suspense>
  );
}
