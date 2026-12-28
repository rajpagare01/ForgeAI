"use client";

import React, { useEffect, useState, useCallback, useRef } from "react";
import QRCode from "qrcode";
import {
  ShieldCheck,
  KeyRound,
  MonitorSmartphone,
  Building2,
  Trash2,
  Copy,
  Check,
  AlertTriangle,
  CheckCircle2,
  Gauge,
  QrCode,
  Eye,
  EyeOff,
} from "lucide-react";
import { useAuth } from "@/lib/auth-context";
import { useTenant } from "@/lib/tenant-context";
import { apiClient, formatUserError } from "@/lib/api-client";
import { Card } from "@/components/ui/card";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { ConfirmDialog } from "@/components/ui/confirm-dialog";

interface ApiKeyItem {
  id: string;
  name: string;
  keyPrefix: string;
  scopes: string[];
  lastUsedAt?: string | null;
  expiresAt?: string | null;
  revokedAt?: string | null;
  createdAt: string;
}

interface SessionItem {
  id: string;
  deviceInfo?: string;
  ipAddress?: string;
  lastActiveAt?: string;
  expiresAt: string;
  createdAt: string;
}

interface MfaSetupResult {
  secret?: string;
  otpauthUri: string;
  recoveryCodes: string[];
  enabled?: boolean;
}

interface MfaStatusResult {
  enabled: boolean;
  enabledAt?: string | null;
  recoveryCodesRemaining?: number;
}

interface CreatedApiKeyResponse {
  id: string;
  name: string;
  keyPrefix: string;
  apiKey: string;
  workspaceId?: string;
  organizationId?: string | null;
  scopes: string[];
  expiresAt?: string | null;
  createdAt: string;
}

export const SecuritySettingsPanel: React.FC = () => {
  const { logout } = useAuth();
  const { currentOrg, isPersonalWorkspace } = useTenant();

  const [mfaCode, setMfaCode] = useState("");
  const [mfaSetup, setMfaSetup] = useState<MfaSetupResult | null>(null);
  const [mfaEnabled, setMfaEnabled] = useState(false);
  const [recoveryCodesRemaining, setRecoveryCodesRemaining] = useState<number | null>(null);
  const [showManualSetup, setShowManualSetup] = useState(false);
  const [revealManualSecret, setRevealManualSecret] = useState(false);
  const [copiedSecret, setCopiedSecret] = useState(false);
  const qrCanvasRef = useRef<HTMLCanvasElement | null>(null);
  const [disablePassword, setDisablePassword] = useState("");
  const [disableCode, setDisableCode] = useState("");

  const [sessions, setSessions] = useState<SessionItem[]>([]);
  const [apiKeys, setApiKeys] = useState<ApiKeyItem[]>([]);
  const [newKeyName, setNewKeyName] = useState("");
  const [newKeyScopes, setNewKeyScopes] = useState("read:projects,write:tasks");
  const [createdRawKey, setCreatedRawKey] = useState<string | null>(null);
  const [copiedKey, setCopiedKey] = useState(false);

  const [ssoProviderType, setSsoProviderType] = useState<"OIDC" | "SAML">("OIDC");
  const [ssoIssuerUrl, setSsoIssuerUrl] = useState("");
  const [ssoClientId, setSsoClientId] = useState("");
  const [ssoClientSecret, setSsoClientSecret] = useState("");
  const [ssoDomainHint, setSsoDomainHint] = useState("");
  const [ssoEnabled, setSsoEnabled] = useState(true);

  const [planTier, setPlanTier] = useState("PRO");
  const [aiRpmLimit, setAiRpmLimit] = useState("120");
  const [aiDailyTokenLimit, setAiDailyTokenLimit] = useState("250000");

  const [purgeConfirmPhrase, setPurgeConfirmPhrase] = useState("");
  const [purgeMfaCode, setPurgeMfaCode] = useState("");
  const [purging, setPurging] = useState(false);

  const [feedback, setFeedback] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [pendingRevokeSession, setPendingRevokeSession] = useState<SessionItem | null>(null);
  const [isRevokingSession, setIsRevokingSession] = useState(false);
  const [pendingRevokeKey, setPendingRevokeKey] = useState<ApiKeyItem | null>(null);
  const [isRevokingKey, setIsRevokingKey] = useState(false);

  const reqSeqRef = useRef(0);
  const logoutTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);

  useEffect(() => {
    return () => {
      if (logoutTimerRef.current) clearTimeout(logoutTimerRef.current);
    };
  }, []);

  const loadSecurityState = useCallback(async () => {
    const seq = ++reqSeqRef.current;
    setError(null);
    // Reset org-scoped fields immediately so switching orgs never displays stale SSO/quota settings
    setSsoProviderType("OIDC");
    setSsoEnabled(true);
    setCreatedRawKey(null);
    setCopiedKey(false);
    setSsoIssuerUrl("");
    setSsoClientId("");
    setSsoClientSecret("");
    setSsoDomainHint("");
    setPlanTier("PRO");
    setAiRpmLimit("120");
    setAiDailyTokenLimit("250000");
    try {
      const [mfaRes, sessRes, keyRes] = await Promise.allSettled([
        apiClient.get<MfaStatusResult>("/api/v1/users/me/mfa"),
        apiClient.get<SessionItem[]>("/api/v1/users/me/sessions"),
        apiClient.get<ApiKeyItem[]>("/api/v1/api-keys"),
      ]);
      if (seq !== reqSeqRef.current) return;
      if (mfaRes.status === "fulfilled" && mfaRes.value) {
        setMfaEnabled(Boolean(mfaRes.value.enabled));
        if (typeof mfaRes.value.recoveryCodesRemaining === "number") {
          setRecoveryCodesRemaining(mfaRes.value.recoveryCodesRemaining);
        }
      }
      if (sessRes.status === "fulfilled" && Array.isArray(sessRes.value)) {
        setSessions(sessRes.value);
      }
      if (keyRes.status === "fulfilled" && Array.isArray(keyRes.value)) {
        setApiKeys(keyRes.value);
      }
      if ([mfaRes, sessRes, keyRes].every((r) => r.status === "rejected")) {
        setError("Unable to load account security settings. Please retry.");
      }
      if (!isPersonalWorkspace && currentOrg?.id) {
        const [quotaRes, ssoRes] = await Promise.allSettled([
          apiClient.get<{ planTier?: string; aiRpmLimit?: number; aiDailyTokenLimit?: number }>(
            `/api/v1/organizations/${currentOrg.id}/quotas`
          ),
          apiClient.get<Array<{ providerType?: "OIDC" | "SAML"; issuerUrl?: string; clientId?: string; domainHint?: string; enabled?: boolean }>>(
            `/api/v1/organizations/${currentOrg.id}/sso`
          ),
        ]);
        if (seq !== reqSeqRef.current) return;
        if (quotaRes.status === "fulfilled" && quotaRes.value) {
          if (quotaRes.value.planTier) setPlanTier(quotaRes.value.planTier);
          if (quotaRes.value.aiRpmLimit) setAiRpmLimit(String(quotaRes.value.aiRpmLimit));
          if (quotaRes.value.aiDailyTokenLimit) setAiDailyTokenLimit(String(quotaRes.value.aiDailyTokenLimit));
        }
        if (ssoRes.status === "fulfilled" && Array.isArray(ssoRes.value) && ssoRes.value.length > 0) {
          const first = ssoRes.value[0];
          if (first.providerType === "OIDC" || first.providerType === "SAML") setSsoProviderType(first.providerType);
          if (first.issuerUrl) setSsoIssuerUrl(first.issuerUrl);
          if (first.clientId) setSsoClientId(first.clientId);
          if (first.domainHint) setSsoDomainHint(first.domainHint);
          if (typeof first.enabled === "boolean") setSsoEnabled(first.enabled);
        }
      }
    } catch (err) {
      if (seq === reqSeqRef.current) {
        console.warn("Security state hydration failed:", err);
        setError(formatUserError(err, "Unable to load security settings."));
      }
    }
  }, [currentOrg?.id, isPersonalWorkspace]);

  useEffect(() => {
    void loadSecurityState();
  }, [loadSecurityState]);

  useEffect(() => {
    if (!mfaSetup?.otpauthUri || !qrCanvasRef.current || mfaEnabled) return;
    void QRCode.toCanvas(qrCanvasRef.current, mfaSetup.otpauthUri, {
      width: 176,
      margin: 1,
      color: { dark: "#09090B", light: "#FFFFFF" },
    }).catch(() => {
      // fallback manual key toggle remains available
    });
  }, [mfaSetup?.otpauthUri, mfaEnabled]);

  const handleStartMfa = async () => {
    setError(null);
    setFeedback(null);
    setShowManualSetup(false);
    setRevealManualSecret(false);
    setCopiedSecret(false);
    try {
      const res = await apiClient.post<MfaSetupResult>("/api/v1/users/me/mfa/setup", {});
      setMfaSetup(res);
    } catch (err) {
      setError(formatUserError(err, "Failed to initiate MFA setup"));
    }
  };

  const handleVerifyMfa = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    try {
      const status = await apiClient.post<MfaStatusResult>("/api/v1/users/me/mfa/verify", { code: mfaCode.trim() });
      setMfaEnabled(true);
      setMfaSetup(null);
      setShowManualSetup(false);
      setRevealManualSecret(false);
      setMfaCode("");
      if (typeof status?.recoveryCodesRemaining === "number") {
        setRecoveryCodesRemaining(status.recoveryCodesRemaining);
      }
      setFeedback("Two-factor TOTP authentication activated.");
    } catch (err) {
      setError(formatUserError(err, "Invalid TOTP verification code"));
    }
  };

  const handleDisableMfa = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    try {
      await apiClient.request("/api/v1/users/me/mfa", {
        method: "DELETE",
        body: JSON.stringify({ currentPassword: disablePassword, code: disableCode.trim() }),
      });
      setMfaEnabled(false);
      setMfaSetup(null);
      setDisablePassword("");
      setDisableCode("");
      setFeedback("TOTP MFA has been disabled.");
    } catch (err) {
      setError(formatUserError(err, "Failed to disable MFA"));
    }
  };

  const handleRevokeSession = async (sessionId: string) => {
    setError(null);
    setIsRevokingSession(true);
    try {
      await apiClient.delete(`/api/v1/users/me/sessions/${sessionId}`);
      setSessions((prev) => prev.filter((s) => s.id !== sessionId));
      setPendingRevokeSession(null);
      setFeedback("Session revoked.");
    } catch (err) {
      setError(formatUserError(err, "Failed to revoke session"));
    } finally {
      setIsRevokingSession(false);
    }
  };

  const handleCreateApiKey = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    setCreatedRawKey(null);
    try {
      const scopes = newKeyScopes
        .split(",")
        .map((s) => s.trim())
        .filter(Boolean);
      const res = await apiClient.post<CreatedApiKeyResponse>("/api/v1/api-keys", {
        name: newKeyName.trim(),
        ...(currentOrg?.id && !isPersonalWorkspace ? { organizationId: currentOrg.id } : {}),
        scopes,
      });
      setCreatedRawKey(res.apiKey);
      setCopiedKey(false);
      setApiKeys((prev) => [
        {
          id: res.id,
          name: res.name,
          keyPrefix: res.keyPrefix,
          scopes: res.scopes || scopes,
          expiresAt: res.expiresAt,
          createdAt: res.createdAt,
        },
        ...prev,
      ]);
      setNewKeyName("");
      setFeedback("API key generated. Copy the secret now — it will never be displayed again.");
    } catch (err) {
      setError(formatUserError(err, "Failed to create API key"));
    }
  };

  const handleRevokeApiKey = async (keyId: string) => {
    setError(null);
    setIsRevokingKey(true);
    try {
      await apiClient.delete(`/api/v1/api-keys/${keyId}`);
      setApiKeys((prev) => prev.filter((k) => k.id !== keyId));
      setPendingRevokeKey(null);
      setFeedback("API key revoked.");
    } catch (err) {
      setError(formatUserError(err, "Failed to revoke API key"));
    } finally {
      setIsRevokingKey(false);
    }
  };

  const handleSaveSso = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!currentOrg?.id) return;
    setError(null);
    try {
      await apiClient.put(`/api/v1/organizations/${currentOrg.id}/sso`, {
        providerType: ssoProviderType,
        issuerUrl: ssoIssuerUrl.trim(),
        clientId: ssoClientId.trim(),
        clientSecret: ssoClientSecret.trim() || undefined,
        domainHint: ssoDomainHint.trim() || undefined,
        enabled: ssoEnabled,
      });
      setSsoClientSecret("");
      setFeedback("Organization SSO configuration saved.");
    } catch (err) {
      setError(formatUserError(err, "Failed to save SSO provider"));
    }
  };

  const handleSaveQuotas = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!currentOrg?.id) return;
    setError(null);
    try {
      await apiClient.put(`/api/v1/organizations/${currentOrg.id}/quotas`, {
        planTier,
        aiRpmLimit: Number(aiRpmLimit),
        aiDailyTokenLimit: Number(aiDailyTokenLimit),
      });
      setFeedback("Organization AI quota limits updated.");
    } catch (err) {
      setError(formatUserError(err, "Failed to update quotas"));
    }
  };

  const handleOrgPurge = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!currentOrg?.id) return;
    setError(null);
    setPurging(true);
    try {
      await apiClient.request(`/api/v1/organizations/${currentOrg.id}/purge`, {
        method: "DELETE",
        body: JSON.stringify({
          confirmationPhrase: purgeConfirmPhrase.trim(),
          mfaCode: purgeMfaCode.trim() || undefined,
        }),
      });
      setFeedback("Organization GDPR erasure initiated across all services. Signing out...");
      if (logoutTimerRef.current) clearTimeout(logoutTimerRef.current);
      logoutTimerRef.current = setTimeout(() => void logout(), 1200);
    } catch (err) {
      setError(formatUserError(err, "Failed to execute organization purge"));
    } finally {
      setPurging(false);
    }
  };

  return (
    <div className="space-y-4">
      {feedback && (
        <div className="flex items-center gap-2 rounded-md border border-emerald-500/30 bg-emerald-950/30 p-3 text-xs text-emerald-300">
          <CheckCircle2 className="h-4 w-4 shrink-0 text-emerald-400" />
          <span>{feedback}</span>
        </div>
      )}
      {error && (
        <div className="flex items-center gap-2 rounded-md border border-rose-500/30 bg-rose-950/30 p-3 text-xs text-rose-300">
          <AlertTriangle className="h-4 w-4 shrink-0 text-rose-400" />
          <span>{error}</span>
        </div>
      )}

      <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
        {/* TOTP MFA Management */}
        <Card className="p-4 border-[#1C1C21] bg-[#0E0E11] space-y-3">
          <div className="flex items-center justify-between border-b border-[#1C1C21] pb-2">
            <div className="flex items-center gap-2">
              <ShieldCheck className="h-4 w-4 text-emerald-400" />
              <h3 className="text-xs font-semibold text-zinc-100">Multi-Factor Authentication (TOTP MFA)</h3>
            </div>
            <Badge variant={mfaEnabled ? "success" : "secondary"} className="text-[10px] font-mono">
              {mfaEnabled ? "ENABLED" : "RFC 6238 READY"}
            </Badge>
          </div>

          {!mfaSetup && !mfaEnabled && (
            <div className="space-y-2.5 text-xs text-zinc-400">
              <p>Protect your ForgeAI account with a time-based 6-digit authenticator code and recovery codes.</p>
              <Button size="sm" onClick={handleStartMfa} className="h-8 text-xs">
                Initialize TOTP Authenticator
              </Button>
            </div>
          )}

          {mfaSetup && !mfaEnabled && (
            <div className="space-y-3 text-xs">
              <div className="rounded border border-[#26262C] bg-[#141418] p-3 space-y-3">
                <div className="flex flex-col sm:flex-row items-center gap-3">
                  <div className="shrink-0 rounded-md bg-white p-1.5 shadow-sm">
                    <canvas
                      ref={qrCanvasRef}
                      width={176}
                      height={176}
                      aria-label="Authenticator TOTP QR Code"
                      className="block rounded-sm"
                    />
                  </div>
                  <div className="space-y-2 text-[11px] text-zinc-300">
                    <div className="flex items-center gap-1.5 font-medium text-zinc-100">
                      <QrCode className="h-3.5 w-3.5 text-emerald-400" />
                      Scan QR code with your authenticator app
                    </div>
                    <p className="text-zinc-400">
                      Use Google Authenticator, 1Password, Microsoft Authenticator, or Authy, then enter the 6-digit code below.
                    </p>
                    {mfaSetup.secret && (
                      <div className="space-y-1.5">
                        <button
                          type="button"
                          onClick={() => setShowManualSetup((v) => !v)}
                          className="text-[11px] text-sky-400 hover:text-sky-300 underline underline-offset-2 cursor-pointer"
                        >
                          {showManualSetup ? "Hide manual setup key" : "Can\u2019t scan? Enter setup key manually"}
                        </button>
                        {showManualSetup && (
                          <div className="flex items-center gap-2 rounded border border-[#26262C] bg-[#09090B] px-2.5 py-1.5">
                            <span className="font-mono text-[11px] text-zinc-200 select-all">
                              {revealManualSecret
                                ? mfaSetup.secret
                                : "\u2022\u2022\u2022\u2022 \u2022\u2022\u2022\u2022 \u2022\u2022\u2022\u2022 \u2022\u2022\u2022\u2022"}
                            </span>
                            <button
                              type="button"
                              onClick={() => setRevealManualSecret((v) => !v)}
                              className="ml-auto text-zinc-400 hover:text-zinc-200 cursor-pointer"
                              aria-label={revealManualSecret ? "Hide setup key" : "Reveal setup key"}
                            >
                              {revealManualSecret ? <EyeOff className="h-3.5 w-3.5" /> : <Eye className="h-3.5 w-3.5" />}
                            </button>
                            <button
                              type="button"
                              onClick={() => {
                                if (!mfaSetup.secret) return;
                                void navigator.clipboard
                                  ?.writeText(mfaSetup.secret)
                                  .then(() => setCopiedSecret(true))
                                  .catch(() => setError("Unable to copy setup key to clipboard."));
                              }}
                              className="inline-flex items-center gap-1 text-[10px] text-sky-300 hover:text-sky-200 cursor-pointer"
                            >
                              {copiedSecret ? <Check className="h-3 w-3" /> : <Copy className="h-3 w-3" />}
                              {copiedSecret ? "Copied" : "Copy"}
                            </button>
                          </div>
                        )}
                      </div>
                    )}
                  </div>
                </div>
                <div className="pt-1 text-[11px] font-medium text-zinc-300">Single-Use Recovery Codes (save offline):</div>
                <div className="grid grid-cols-2 gap-1 font-mono text-[10px] text-amber-300">
                  {(Array.isArray(mfaSetup.recoveryCodes) ? mfaSetup.recoveryCodes : []).map((c) => (
                    <span key={c} className="rounded bg-[#09090B] px-1.5 py-0.5 border border-[#26262C]">{c}</span>
                  ))}
                </div>
              </div>
              <form onSubmit={handleVerifyMfa} className="flex gap-2">
                <label htmlFor="mfa-verify-code" className="sr-only">
                  6-digit TOTP verification code
                </label>
                <Input
                  id="mfa-verify-code"
                  type="text"
                  autoComplete="one-time-code"
                  placeholder="Enter 6-digit TOTP code"
                  value={mfaCode}
                  onChange={(e) => setMfaCode(e.target.value)}
                  required
                />
                <Button type="submit" size="sm" className="h-9 text-xs shrink-0">Verify &amp; Activate</Button>
              </form>
            </div>
          )}

          {mfaEnabled && (
            <form onSubmit={handleDisableMfa} className="space-y-2 text-xs">
              <p className="text-[11px] text-zinc-400">
                MFA is active{typeof recoveryCodesRemaining === "number" ? ` (${recoveryCodesRemaining} recovery codes remaining)` : ""}. Verify current password + TOTP code to disable:
              </p>
              <div className="grid grid-cols-1 sm:grid-cols-2 gap-2">
                <div>
                  <label htmlFor="mfa-disable-password" className="sr-only">
                    Current password
                  </label>
                  <Input
                    id="mfa-disable-password"
                    type="password"
                    autoComplete="current-password"
                    placeholder="Current password"
                    value={disablePassword}
                    onChange={(e) => setDisablePassword(e.target.value)}
                    required
                  />
                </div>
                <div>
                  <label htmlFor="mfa-disable-code" className="sr-only">
                    TOTP or recovery code
                  </label>
                  <Input
                    id="mfa-disable-code"
                    type="text"
                    autoComplete="one-time-code"
                    placeholder="TOTP or recovery code"
                    value={disableCode}
                    onChange={(e) => setDisableCode(e.target.value)}
                    required
                  />
                </div>
              </div>
              <Button type="submit" size="sm" variant="outline" className="h-8 text-xs border-rose-800/50 text-rose-300">
                Disable MFA
              </Button>
            </form>
          )}
        </Card>

        {/* Active Sessions */}
        <Card className="p-4 border-[#1C1C21] bg-[#0E0E11] space-y-3">
          <div className="flex items-center justify-between border-b border-[#1C1C21] pb-2">
            <div className="flex items-center gap-2">
              <MonitorSmartphone className="h-4 w-4 text-sky-400" />
              <h3 className="text-xs font-semibold text-zinc-100">Active Sessions &amp; Devices</h3>
            </div>
            <Badge variant="outline" className="text-[10px] font-mono">{sessions.length} active</Badge>
          </div>
          <div className="space-y-2 max-h-56 overflow-y-auto">
            {sessions.length === 0 ? (
              <p className="text-xs text-zinc-500">No active device sessions loaded.</p>
            ) : (
              sessions.map((s) => (
                <div
                  key={s.id}
                  className="flex items-center justify-between gap-2 rounded border border-[#1C1C21] bg-[#141418] px-3 py-2 text-xs"
                >
                  <div className="min-w-0">
                    <div className="truncate font-medium text-zinc-200">{s.deviceInfo || "Web Browser Session"}</div>
                    <div className="font-mono text-[10px] text-zinc-500">
                      IP: {s.ipAddress || "recorded"} · Expires {new Date(s.expiresAt).toLocaleDateString()}
                    </div>
                  </div>
                  <Button
                    type="button"
                    size="sm"
                    variant="outline"
                    onClick={() => setPendingRevokeSession(s)}
                    aria-label={`Revoke session ${s.deviceInfo || s.id}`}
                    className="h-7 px-2 text-[11px] border-[#26262C] text-rose-300 hover:bg-rose-950/30"
                  >
                    Revoke
                  </Button>
                </div>
              ))
            )}
          </div>
        </Card>
      </div>

      {/* Scoped API Keys (PATs) */}
      <Card className="p-4 border-[#1C1C21] bg-[#0E0E11] space-y-3">
        <div className="flex items-center justify-between border-b border-[#1C1C21] pb-2">
          <div className="flex items-center gap-2">
            <KeyRound className="h-4 w-4 text-amber-400" />
            <h3 className="text-xs font-semibold text-zinc-100">Scoped API Keys (Personal &amp; CI Access Tokens)</h3>
          </div>
          <span className="font-mono text-[10px] text-zinc-500">Header: X-API-Key: fai_...</span>
        </div>

        <form onSubmit={handleCreateApiKey} className="grid grid-cols-1 md:grid-cols-3 gap-2">
          <div>
            <label htmlFor="new-api-key-name" className="sr-only">API key label</label>
            <Input
              id="new-api-key-name"
              type="text"
              placeholder="Key label (e.g. GitHub CI Runner)"
              value={newKeyName}
              onChange={(e) => setNewKeyName(e.target.value)}
              required
            />
          </div>
          <div>
            <label htmlFor="new-api-key-scopes" className="sr-only">API key scopes</label>
            <Input
              id="new-api-key-scopes"
              type="text"
              placeholder="Scopes CSV (e.g. read:projects,write:testing)"
              value={newKeyScopes}
              onChange={(e) => setNewKeyScopes(e.target.value)}
            />
          </div>
          <Button type="submit" size="sm" className="h-9 text-xs">Generate API Key</Button>
        </form>

        {createdRawKey && (
          <div className="flex items-center justify-between gap-2 rounded border border-amber-500/40 bg-amber-950/20 px-3 py-2 text-xs">
            <span className="font-mono text-amber-200 break-all">{createdRawKey}</span>
            <button
              type="button"
              onClick={() => {
                void navigator.clipboard
                  ?.writeText(createdRawKey)
                  .then(() => setCopiedKey(true))
                  .catch(() => setError("Unable to copy API key to clipboard."));
              }}
              className="inline-flex items-center gap-1 rounded border border-amber-500/30 px-2 py-1 text-[10px] text-amber-200 cursor-pointer shrink-0"
            >
              {copiedKey ? <Check className="h-3 w-3" /> : <Copy className="h-3 w-3" />}
              {copiedKey ? "Copied" : "Copy Once"}
            </button>
          </div>
        )}

        <div className="space-y-2">
          {apiKeys.map((k) => (
            <div
              key={k.id}
              className="flex items-center justify-between gap-2 rounded border border-[#1C1C21] bg-[#141418] px-3 py-2 text-xs"
            >
              <div className="min-w-0">
                <div className="flex items-center gap-2">
                  <span className="font-medium text-zinc-100">{k.name}</span>
                  <span className="font-mono text-[10px] text-zinc-400">{k.keyPrefix}•••</span>
                </div>
                <div className="font-mono text-[10px] text-zinc-500">
                  Scopes: {k.scopes?.join(", ") || "*"}
                </div>
              </div>
              <button
                type="button"
                onClick={() => setPendingRevokeKey(k)}
                className="rounded p-1.5 text-zinc-500 hover:text-rose-400 cursor-pointer"
                aria-label={`Revoke key ${k.name}`}
              >
                <Trash2 className="h-3.5 w-3.5" />
              </button>
            </div>
          ))}
        </div>
      </Card>

      {/* Organization Enterprise Controls (SSO, Quotas & GDPR Erasure) */}
      {!isPersonalWorkspace && currentOrg && (
        <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
          <Card className="p-4 border-[#1C1C21] bg-[#0E0E11] space-y-3">
            <div className="flex items-center gap-2 border-b border-[#1C1C21] pb-2">
              <Building2 className="h-4 w-4 text-purple-400" />
              <h3 className="text-xs font-semibold text-zinc-100">Enterprise SSO (OIDC / SAML 2.0)</h3>
            </div>
            <form onSubmit={handleSaveSso} className="space-y-2.5 text-xs">
              <div className="grid grid-cols-1 sm:grid-cols-2 gap-2">
                <div>
                  <label htmlFor="sso-provider-type" className="sr-only">SSO provider protocol</label>
                  <select
                    id="sso-provider-type"
                    value={ssoProviderType}
                    onChange={(e) => setSsoProviderType(e.target.value as "OIDC" | "SAML")}
                    className="h-9 w-full rounded-md border border-[#26262C] bg-[#09090B] px-3 text-xs text-zinc-100"
                  >
                    <option value="OIDC">OIDC</option>
                    <option value="SAML">SAML 2.0</option>
                  </select>
                </div>
                <div>
                  <label htmlFor="sso-domain-hint" className="sr-only">SSO email domain hint</label>
                  <Input
                    id="sso-domain-hint"
                    placeholder="Domain hint (e.g. acme.com)"
                    value={ssoDomainHint}
                    onChange={(e) => setSsoDomainHint(e.target.value)}
                  />
                </div>
              </div>
              <div>
                <label htmlFor="sso-issuer-url" className="sr-only">SSO issuer URL</label>
                <Input
                  id="sso-issuer-url"
                  placeholder="Issuer URL (e.g. https://login.okta.com/...)"
                  value={ssoIssuerUrl}
                  onChange={(e) => setSsoIssuerUrl(e.target.value)}
                  required
                />
              </div>
              <div className="grid grid-cols-1 sm:grid-cols-2 gap-2">
                <div>
                  <label htmlFor="sso-client-id" className="sr-only">SSO client ID</label>
                  <Input
                    id="sso-client-id"
                    placeholder="Client ID"
                    value={ssoClientId}
                    onChange={(e) => setSsoClientId(e.target.value)}
                    required
                  />
                </div>
                <div>
                  <label htmlFor="sso-client-secret" className="sr-only">SSO client secret</label>
                  <Input
                    id="sso-client-secret"
                    type="password"
                    autoComplete="new-password"
                    placeholder="Client Secret (encrypted at rest)"
                    value={ssoClientSecret}
                    onChange={(e) => setSsoClientSecret(e.target.value)}
                  />
                </div>
              </div>
              <label className="flex items-center gap-2 text-[11px] text-zinc-300">
                <input
                  type="checkbox"
                  checked={ssoEnabled}
                  onChange={(e) => setSsoEnabled(e.target.checked)}
                />
                Enable SSO domain discovery for @{ssoDomainHint || "domain"}
              </label>
              <Button type="submit" size="sm" className="h-8 text-xs">Save SSO Provider</Button>
            </form>
          </Card>

          <div className="space-y-4">
            <Card className="p-4 border-[#1C1C21] bg-[#0E0E11] space-y-3">
              <div className="flex items-center gap-2 border-b border-[#1C1C21] pb-2">
                <Gauge className="h-4 w-4 text-cyan-400" />
                <h3 className="text-xs font-semibold text-zinc-100">Organization AI Rate &amp; Token Quotas</h3>
              </div>
              <form onSubmit={handleSaveQuotas} className="grid grid-cols-1 sm:grid-cols-3 gap-2 text-xs">
                <div>
                  <label htmlFor="quota-plan-tier" className="sr-only">Plan tier</label>
                  <select
                    id="quota-plan-tier"
                    value={planTier}
                    onChange={(e) => setPlanTier(e.target.value)}
                    className="h-9 w-full rounded-md border border-[#26262C] bg-[#09090B] px-3 text-xs text-zinc-100"
                  >
                    <option value="FREE">FREE</option>
                    <option value="PRO">PRO</option>
                    <option value="ENTERPRISE">ENTERPRISE</option>
                  </select>
                </div>
                <div>
                  <label htmlFor="quota-ai-rpm" className="sr-only">AI requests per minute limit</label>
                  <Input
                    id="quota-ai-rpm"
                    type="number"
                    placeholder="AI RPM"
                    value={aiRpmLimit}
                    onChange={(e) => setAiRpmLimit(e.target.value)}
                  />
                </div>
                <div>
                  <label htmlFor="quota-daily-tokens" className="sr-only">Daily AI token limit</label>
                  <Input
                    id="quota-daily-tokens"
                    type="number"
                    placeholder="Daily tokens"
                    value={aiDailyTokenLimit}
                    onChange={(e) => setAiDailyTokenLimit(e.target.value)}
                  />
                </div>
                <Button type="submit" size="sm" className="sm:col-span-3 h-8 text-xs">Update Quota Policy</Button>
              </form>
            </Card>

            <Card className="p-4 border-rose-900/50 bg-rose-950/10 space-y-2.5">
              <div className="flex items-center gap-2 text-xs font-semibold text-rose-300">
                <AlertTriangle className="h-4 w-4 text-rose-400" />
                GDPR Tenant Offboarding &amp; Erasure (OWNER only)
              </div>
              <p className="text-[11px] text-zinc-400">
                Permanently deletes organization projects, repositories, test runs, attachments, and pgvector embeddings
                while retaining immutable audit proof. Type <span className="font-mono text-rose-300">PURGE {currentOrg.slug}</span>.
              </p>
              <form onSubmit={handleOrgPurge} className="grid grid-cols-1 sm:grid-cols-3 gap-2">
                <div>
                  <label htmlFor="org-purge-phrase" className="sr-only">Confirmation phrase</label>
                  <Input
                    id="org-purge-phrase"
                    placeholder={`PURGE ${currentOrg.slug}`}
                    value={purgeConfirmPhrase}
                    onChange={(e) => setPurgeConfirmPhrase(e.target.value)}
                    required
                  />
                </div>
                <div>
                  <label htmlFor="org-purge-mfa" className="sr-only">MFA code</label>
                  <Input
                    id="org-purge-mfa"
                    autoComplete="one-time-code"
                    placeholder="MFA code (if enabled)"
                    value={purgeMfaCode}
                    onChange={(e) => setPurgeMfaCode(e.target.value)}
                  />
                </div>
                <Button
                  type="submit"
                  size="sm"
                  disabled={purging}
                  className="h-9 bg-rose-600 hover:bg-rose-500 text-white text-xs"
                >
                  {purging ? "Purging..." : "Purge Organization"}
                </Button>
              </form>
            </Card>
          </div>
        </div>
      )}

      <ConfirmDialog
        open={Boolean(pendingRevokeSession)}
        onOpenChange={(open) => {
          if (!open && !isRevokingSession) setPendingRevokeSession(null);
        }}
        onConfirm={async () => {
          if (!pendingRevokeSession) return;
          await handleRevokeSession(pendingRevokeSession.id);
        }}
        title="Revoke active session?"
        description={
          pendingRevokeSession
            ? `Sign out "${pendingRevokeSession.deviceInfo || "Web Browser Session"}" (${pendingRevokeSession.ipAddress || "unknown IP"})? That device will need to authenticate again.`
            : ""
        }
        confirmLabel="Revoke session"
        variant="destructive"
        isPending={isRevokingSession}
      />

      <ConfirmDialog
        open={Boolean(pendingRevokeKey)}
        onOpenChange={(open) => {
          if (!open && !isRevokingKey) setPendingRevokeKey(null);
        }}
        onConfirm={async () => {
          if (!pendingRevokeKey) return;
          await handleRevokeApiKey(pendingRevokeKey.id);
        }}
        title="Revoke API key?"
        description={
          pendingRevokeKey
            ? `Permanently revoke "${pendingRevokeKey.name}" (${pendingRevokeKey.keyPrefix}•••)? Any CI pipelines or scripts using this token will immediately lose access.`
            : ""
        }
        confirmLabel="Revoke API key"
        variant="destructive"
        isPending={isRevokingKey}
      />
    </div>
  );
};
