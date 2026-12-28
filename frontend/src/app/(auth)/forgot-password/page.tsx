"use client";

import React, { useState } from "react";
import Link from "next/link";
import { Mail, ArrowLeft, CheckCircle2, AlertCircle } from "lucide-react";
import { apiClient, formatUserError } from "@/lib/api-client";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";

export default function ForgotPasswordPage() {
  const emailId = React.useId();
  const [email, setEmail] = useState("");
  const [submitting, setSubmitting] = useState(false);
  const [submitted, setSubmitted] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    setSubmitting(true);
    try {
      await apiClient.post("/api/v1/auth/forgot-password", { email: email.trim() }, { skipAuth: true });
      setSubmitted(true);
    } catch (err) {
      setError(formatUserError(err, "Unable to process password reset request."));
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
          <h1 className="text-base font-semibold text-zinc-100">Reset your password</h1>
          <p className="text-xs text-zinc-400">
            Enter your work email and we will issue a single-use 30-minute reset link.
          </p>
        </div>

        {error && (
          <div className="flex items-center gap-2 rounded-md border border-rose-900/60 bg-rose-950/20 p-2.5 text-xs text-rose-300">
            <AlertCircle className="h-4 w-4 shrink-0 text-rose-400" />
            <span>{error}</span>
          </div>
        )}

        {submitted ? (
          <div className="space-y-4">
            <div className="flex items-start gap-2.5 rounded-md border border-emerald-500/30 bg-emerald-950/20 p-3 text-xs text-emerald-300">
              <CheckCircle2 className="h-4 w-4 shrink-0 text-emerald-400 mt-0.5" />
              <span>
                If an account exists for <strong className="font-mono">{email}</strong>, password reset instructions
                have been dispatched. Check your configured email or event relay.
              </span>
            </div>
            <Link
              href="/reset-password"
              className="flex w-full h-8 items-center justify-center rounded-md border border-[#26262C] bg-[#141418] hover:bg-[#1C1C21] text-xs font-medium text-zinc-200"
            >
              Already have a reset token? Enter it here &rarr;
            </Link>
          </div>
        ) : (
          <form onSubmit={handleSubmit} className="space-y-3">
            <div className="space-y-1">
              <label htmlFor={emailId} className="text-xs font-medium text-zinc-200">Work Email</label>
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
            <Button
              type="submit"
              disabled={submitting}
              className="w-full h-8 text-xs font-medium bg-zinc-100 hover:bg-zinc-200 text-zinc-900"
            >
              {submitting ? "Sending Reset Request..." : "Send Reset Link"}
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
