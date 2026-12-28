"use client";

import React, { useCallback, useEffect, useState } from "react";
import { useAuth } from "@/lib/auth-context";
import { apiClient, formatUserError } from "@/lib/api-client";
import { UserProfile } from "@/types";
import {
  AlertCircle,
  CheckCircle2,
  KeyRound,
  Loader2,
  LogOut,
  Mail,
  ShieldAlert,
  User as UserIcon,
} from "lucide-react";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import {
  Dialog,
  DialogClose,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog";

export default function ProfileSettingsPage() {
  const firstNameId = React.useId();
  const lastNameId = React.useId();
  const usernameId = React.useId();
  const newEmailId = React.useId();
  const emailVerifyTokenId = React.useId();
  const currentPasswordId = React.useId();
  const newPasswordId = React.useId();
  const { logout } = useAuth();
  const [profile, setProfile] = useState<UserProfile | null>(null);
  const [isLoading, setIsLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  // Profile fields
  const [firstName, setFirstName] = useState("");
  const [lastName, setLastName] = useState("");
  const [savingName, setSavingName] = useState(false);

  // Username
  const [username, setUsername] = useState("");
  const [savingUsername, setSavingUsername] = useState(false);

  // Email change (2-step)
  const [newEmail, setNewEmail] = useState("");
  const [emailVerifyToken, setEmailVerifyToken] = useState("");
  const [requestingEmail, setRequestingEmail] = useState(false);
  const [verifyingEmail, setVerifyingEmail] = useState(false);

  // Password change
  const [currentPassword, setCurrentPassword] = useState("");
  const [newPassword, setNewPassword] = useState("");
  const [changingPassword, setChangingPassword] = useState(false);

  // Sessions & deactivation
  const [loggingOutAll, setLoggingOutAll] = useState(false);
  const [showDeactivateModal, setShowDeactivateModal] = useState(false);
  const [deactivating, setDeactivating] = useState(false);

  const loadProfile = useCallback(async () => {
    setIsLoading(true);
    setError(null);
    try {
      const data = await apiClient.getUserProfile<UserProfile>();
      setProfile(data);
      setFirstName(data.firstName || "");
      setLastName(data.lastName || "");
      setUsername(data.username || "");
    } catch (err) {
      setError(formatUserError(err, "Failed to load user profile."));
    } finally {
      setIsLoading(false);
    }
  }, []);

  useEffect(() => {
    void loadProfile();
  }, [loadProfile]);

  const handleSaveName = async (e: React.FormEvent) => {
    e.preventDefault();
    setSavingName(true);
    setError(null);
    setNotice(null);
    try {
      const updated = await apiClient.updateUserProfile<UserProfile>({
        firstName: firstName.trim(),
        lastName: lastName.trim(),
      });
      setProfile(updated);
      setNotice("Profile details saved.");
    } catch (err) {
      setError(formatUserError(err, "Failed to update profile."));
    } finally {
      setSavingName(false);
    }
  };

  const handleChangeUsername = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!username.trim()) return;
    setSavingUsername(true);
    setError(null);
    setNotice(null);
    try {
      const updated = await apiClient.changeUsername<UserProfile>(username.trim());
      setProfile(updated);
      setNotice(`Username updated to @${updated.username}.`);
    } catch (err) {
      setError(formatUserError(err, "Failed to update username."));
    } finally {
      setSavingUsername(false);
    }
  };

  const handleRequestEmailChange = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!newEmail.trim()) return;
    setRequestingEmail(true);
    setError(null);
    setNotice(null);
    try {
      const updated = await apiClient.requestEmailChange<UserProfile>(newEmail.trim());
      setProfile(updated);
      setNewEmail("");
      setNotice("Email change verification requested. Enter the verification token below.");
    } catch (err) {
      setError(formatUserError(err, "Failed to request email change."));
    } finally {
      setRequestingEmail(false);
    }
  };

  const handleVerifyEmailChange = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!emailVerifyToken.trim()) return;
    setVerifyingEmail(true);
    setError(null);
    setNotice(null);
    try {
      const updated = await apiClient.verifyEmailChange<UserProfile>(emailVerifyToken.trim());
      setProfile(updated);
      setEmailVerifyToken("");
      setNotice(`Email address verified and updated to ${updated.email}.`);
    } catch (err) {
      setError(formatUserError(err, "Invalid or expired email verification token."));
    } finally {
      setVerifyingEmail(false);
    }
  };

  const handleChangePassword = async (e: React.FormEvent) => {
    e.preventDefault();
    setChangingPassword(true);
    setError(null);
    setNotice(null);
    try {
      await apiClient.changePassword({ currentPassword, newPassword });
      setCurrentPassword("");
      setNewPassword("");
      setNotice("Password updated successfully. All active sessions have been revoked.");
    } catch (err) {
      setError(formatUserError(err, "Failed to change password."));
    } finally {
      setChangingPassword(false);
    }
  };

  const handleLogoutAllDevices = async () => {
    setLoggingOutAll(true);
    setError(null);
    try {
      await apiClient.logoutAllDevices();
      logout();
    } catch (err) {
      setError(formatUserError(err, "Failed to revoke sessions across devices."));
      setLoggingOutAll(false);
    }
  };

  const handleDeactivateAccount = async () => {
    setDeactivating(true);
    setError(null);
    try {
      await apiClient.deactivateAccount();
      setShowDeactivateModal(false);
      logout();
    } catch (err) {
      setError(formatUserError(err, "Failed to deactivate account."));
      setDeactivating(false);
    }
  };

  if (isLoading) {
    return (
      <div className="flex items-center justify-center py-20 text-xs font-mono text-zinc-400">
        <Loader2 className="h-4 w-4 animate-spin mr-2" />
        Loading user profile...
      </div>
    );
  }

  return (
    <div className="space-y-5 max-w-4xl">
      <div className="border-b border-[#1C1C21] pb-4 flex flex-col sm:flex-row sm:items-center justify-between gap-2">
        <div>
          <div className="flex items-center gap-2">
            <UserIcon className="h-4 w-4 text-zinc-300" />
            <h1 className="text-lg font-semibold tracking-tight text-zinc-100">User Profile &amp; Account</h1>
          </div>
          <p className="text-xs text-zinc-400 mt-1">
            Manage personal identity fields, primary email verification, password credentials, and global sessions.
          </p>
        </div>

        {profile && (
          <div className="flex items-center gap-2">
            <Badge variant="outline" className="text-[10px] font-mono border-[#26262C] text-zinc-300">
              @{profile.username}
            </Badge>
            <Badge
              variant="outline"
              className={`text-[10px] font-mono ${
                profile.emailVerified
                  ? "border-emerald-900/60 text-emerald-300"
                  : "border-amber-900/60 text-amber-300"
              }`}
            >
              {profile.emailVerified ? "Verified Email" : "Email Unverified"}
            </Badge>
          </div>
        )}
      </div>

      {notice && (
        <div className="flex items-center gap-2 rounded-md border border-emerald-900/60 bg-emerald-950/20 p-3 text-xs text-emerald-300">
          <CheckCircle2 className="h-4 w-4 shrink-0 text-emerald-400" />
          <span>{notice}</span>
        </div>
      )}

      {error && (
        <div className="flex items-center gap-2 rounded-md border border-rose-900/60 bg-rose-950/20 p-3 text-xs text-rose-300">
          <AlertCircle className="h-4 w-4 shrink-0 text-rose-400" />
          <span>{error}</span>
        </div>
      )}

      {/* Profile Details & Username */}
      <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
        <Card className="border-[#1C1C21] bg-[#0E0E11]">
          <CardHeader className="pb-3">
            <CardTitle className="text-sm text-zinc-100">Display Name</CardTitle>
            <CardDescription className="text-xs text-zinc-400">
              First and last name shown across commits, approvals, and activity timelines.
            </CardDescription>
          </CardHeader>
          <CardContent>
            <form onSubmit={handleSaveName} className="space-y-3">
              <div className="space-y-1">
                <label htmlFor={firstNameId} className="text-xs text-zinc-200">First Name</label>
                <Input
                  id={firstNameId}
                  value={firstName}
                  onChange={(e) => setFirstName(e.target.value)}
                  className="h-8 text-xs"
                />
              </div>
              <div className="space-y-1">
                <label htmlFor={lastNameId} className="text-xs text-zinc-200">Last Name</label>
                <Input
                  id={lastNameId}
                  value={lastName}
                  onChange={(e) => setLastName(e.target.value)}
                  className="h-8 text-xs"
                />
              </div>
              <Button
                type="submit"
                size="sm"
                disabled={savingName}
                className="h-8 text-xs bg-zinc-100 hover:bg-zinc-200 text-zinc-900"
              >
                {savingName ? "Saving..." : "Save Profile"}
              </Button>
            </form>
          </CardContent>
        </Card>

        <Card className="border-[#1C1C21] bg-[#0E0E11]">
          <CardHeader className="pb-3">
            <CardTitle className="text-sm text-zinc-100">Username</CardTitle>
            <CardDescription className="text-xs text-zinc-400">
              Used for `@mentions` in task comments and organization rosters.
            </CardDescription>
          </CardHeader>
          <CardContent>
            <form onSubmit={handleChangeUsername} className="space-y-3">
              <div className="space-y-1">
                <label htmlFor={usernameId} className="text-xs text-zinc-200">Handle</label>
                <Input
                  id={usernameId}
                  value={username}
                  onChange={(e) => setUsername(e.target.value)}
                  className="h-8 text-xs font-mono"
                  required
                />
              </div>
              <Button
                type="submit"
                size="sm"
                variant="outline"
                disabled={savingUsername || !username.trim()}
                className="h-8 text-xs border-[#26262C]"
              >
                {savingUsername ? "Updating..." : "Update Username"}
              </Button>
            </form>
          </CardContent>
        </Card>
      </div>

      {/* Email Change */}
      <Card className="border-[#1C1C21] bg-[#0E0E11]">
        <CardHeader className="pb-3">
          <CardTitle className="text-sm text-zinc-100 flex items-center gap-2">
            <Mail className="h-4 w-4 text-zinc-400" />
            Email Address
          </CardTitle>
          <CardDescription className="text-xs text-zinc-400">
            Current email: <span className="font-mono text-zinc-200">{profile?.email}</span>
            {profile?.pendingEmail && (
              <span className="ml-2 text-amber-300 font-mono">
                (Pending verification: {profile.pendingEmail})
              </span>
            )}
          </CardDescription>
        </CardHeader>
        <CardContent className="grid grid-cols-1 md:grid-cols-2 gap-4">
          <form onSubmit={handleRequestEmailChange} className="space-y-2">
            <label htmlFor={newEmailId} className="text-xs text-zinc-200 block">Request Email Change</label>
            <Input
              id={newEmailId}
              type="email"
              placeholder="new-email@company.com"
              value={newEmail}
              onChange={(e) => setNewEmail(e.target.value)}
              className="h-8 text-xs"
              required
            />
            <Button type="submit" size="sm" variant="outline" disabled={requestingEmail} className="h-8 text-xs border-[#26262C]">
              {requestingEmail ? "Requesting..." : "Request Verification Token"}
            </Button>
          </form>

          <form onSubmit={handleVerifyEmailChange} className="space-y-2">
            <label htmlFor={emailVerifyTokenId} className="text-xs text-zinc-200 block">Verify Pending Email</label>
            <Input
              id={emailVerifyTokenId}
              placeholder="Paste email verification token..."
              value={emailVerifyToken}
              onChange={(e) => setEmailVerifyToken(e.target.value)}
              className="h-8 text-xs font-mono"
              required
            />
            <Button type="submit" size="sm" disabled={verifyingEmail || !emailVerifyToken.trim()} className="h-8 text-xs bg-zinc-100 hover:bg-zinc-200 text-zinc-900">
              {verifyingEmail ? "Verifying..." : "Confirm Email Change"}
            </Button>
          </form>
        </CardContent>
      </Card>

      {/* Password & Sessions */}
      <Card className="border-[#1C1C21] bg-[#0E0E11]">
        <CardHeader className="pb-3">
          <CardTitle className="text-sm text-zinc-100 flex items-center gap-2">
            <KeyRound className="h-4 w-4 text-zinc-400" />
            Change Password &amp; Device Sessions
          </CardTitle>
          <CardDescription className="text-xs text-zinc-400">
            Changing your password revokes all active refresh tokens and sessions across every device.
          </CardDescription>
        </CardHeader>
        <CardContent className="space-y-4">
          <form onSubmit={handleChangePassword} className="grid grid-cols-1 sm:grid-cols-3 gap-2">
            <div>
              <label htmlFor={currentPasswordId} className="sr-only">Current password</label>
              <Input
                id={currentPasswordId}
                type="password"
                autoComplete="current-password"
                placeholder="Current password"
                value={currentPassword}
                onChange={(e) => setCurrentPassword(e.target.value)}
                className="h-8 text-xs"
                required
              />
            </div>
            <div>
              <label htmlFor={newPasswordId} className="sr-only">New password</label>
              <Input
                id={newPasswordId}
                type="password"
                autoComplete="new-password"
                placeholder="New password"
                value={newPassword}
                onChange={(e) => setNewPassword(e.target.value)}
                className="h-8 text-xs"
                required
              />
            </div>
            <Button type="submit" size="sm" disabled={changingPassword} className="h-8 text-xs bg-zinc-100 hover:bg-zinc-200 text-zinc-900">
              {changingPassword ? "Updating..." : "Update Password"}
            </Button>
          </form>

          <div className="pt-3 border-t border-[#1C1C21] flex flex-col sm:flex-row sm:items-center justify-between gap-2">
            <div className="text-xs text-zinc-400">
              Force-invalidate every active web and CLI session signed in to your account.
            </div>
            <Button
              type="button"
              variant="outline"
              size="sm"
              disabled={loggingOutAll}
              onClick={() => void handleLogoutAllDevices()}
              className="h-8 text-xs gap-1.5 border-[#26262C] text-zinc-200"
            >
              <LogOut className="h-3.5 w-3.5" />
              {loggingOutAll ? "Signing Out..." : "Sign Out of All Devices"}
            </Button>
          </div>
        </CardContent>
      </Card>

      {/* Deactivate Account */}
      <Card className="border-rose-900/60 bg-[#0E0E11] p-4 flex flex-col sm:flex-row sm:items-center justify-between gap-3">
        <div className="flex items-start gap-2.5">
          <ShieldAlert className="h-4 w-4 text-rose-400 shrink-0 mt-0.5" />
          <div>
            <h2 className="text-sm font-semibold text-rose-300">Deactivate Account</h2>
            <p className="text-xs text-zinc-400">
              Immediately suspend account access and revoke all active tokens.
            </p>
          </div>
        </div>
        <Button
          type="button"
          variant="outline"
          size="sm"
          onClick={() => setShowDeactivateModal(true)}
          className="h-8 text-xs border-rose-900/60 text-rose-300 hover:bg-rose-950/30 shrink-0"
        >
          Deactivate Account
        </Button>
      </Card>

      <Dialog open={showDeactivateModal} onOpenChange={setShowDeactivateModal}>
        <DialogHeader>
          <div className="flex items-center justify-between w-full">
            <DialogTitle>Confirm Account Deactivation</DialogTitle>
            <DialogClose onClose={() => setShowDeactivateModal(false)} />
          </div>
          <DialogDescription>
            Are you sure you want to deactivate <strong>{profile?.email}</strong>? You will be signed out immediately across all devices.
          </DialogDescription>
        </DialogHeader>
        <DialogFooter>
          <Button variant="outline" size="sm" onClick={() => setShowDeactivateModal(false)} className="h-8 text-xs border-[#26262C]">
            Cancel
          </Button>
          <Button
            variant="destructive"
            size="sm"
            disabled={deactivating}
            onClick={() => void handleDeactivateAccount()}
            className="h-8 text-xs"
          >
            {deactivating ? "Deactivating..." : "Deactivate Forever"}
          </Button>
        </DialogFooter>
      </Dialog>
    </div>
  );
}
