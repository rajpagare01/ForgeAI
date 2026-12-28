"use client";

import React, { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { useTenant } from "@/lib/tenant-context";
import { useAuth } from "@/lib/auth-context";
import { apiClient, formatUserError } from "@/lib/api-client";
import {
  OrganizationInvitation,
  OrganizationMember,
  RoleRecord,
  RoleScope,
  Team,
  TeamMembershipRecord,
} from "@/types";
import {
  AlertCircle,
  Building2,
  CheckCircle2,
  Copy,
  KeyRound,
  Loader2,
  MailPlus,
  Plus,
  RefreshCw,
  Shield,
  ShieldAlert,
  Trash2,
  UserCheck,
  UserPlus,
  Users,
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
import { ConfirmDialog } from "@/components/ui/confirm-dialog";

type OrgTab = "members" | "invitations" | "teams" | "roles" | "danger";

const PERMISSION_CATALOG: { code: string; label: string }[] = [
  { code: "ORGANIZATION_UPDATE", label: "Organization Update" },
  { code: "ORGANIZATION_DELETE", label: "Organization Delete" },
  { code: "MEMBER_INVITE", label: "Member Invite" },
  { code: "MEMBER_REMOVE", label: "Member Remove" },
  { code: "ROLE_ASSIGN", label: "Role Assign" },
  { code: "ROLE_ADMINISTER", label: "Role Administer" },
  { code: "TEAM_CREATE", label: "Team Create" },
  { code: "TEAM_UPDATE", label: "Team Update" },
  { code: "TEAM_DELETE", label: "Team Delete" },
  { code: "TEAM_MEMBER_ADD", label: "Team Member Add" },
  { code: "TEAM_MEMBER_REMOVE", label: "Team Member Remove" },
  { code: "PROJECT_READ", label: "Project Read" },
  { code: "PROJECT_CREATE", label: "Project Create" },
  { code: "PROJECT_UPDATE", label: "Project Update" },
  { code: "PROJECT_DELETE", label: "Project Delete" },
];

export default function OrganizationSettingsPage() {
  const {
    currentOrg,
    isPersonalWorkspace,
    isLoading: isTenantLoading,
    refreshOrganizations,
    switchToPersonalWorkspace,
  } = useTenant();
  const { user } = useAuth();

  const [activeTab, setActiveTab] = useState<OrgTab>("members");
  const [members, setMembers] = useState<OrganizationMember[]>([]);
  const [myMembership, setMyMembership] = useState<OrganizationMember | null>(null);
  const [invitations, setInvitations] = useState<OrganizationInvitation[]>([]);
  const [teams, setTeams] = useState<Team[]>([]);
  const [roles, setRoles] = useState<RoleRecord[]>([]);

  const [isLoading, setIsLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  // Members actions
  const [addMemberUserId, setAddMemberUserId] = useState("");
  const [addMemberRole, setAddMemberRole] = useState("DEVELOPER");
  const [isAddingMember, setIsAddingMember] = useState(false);
  const [memberToRemove, setMemberToRemove] = useState<OrganizationMember | null>(null);
  const [isRemovingMember, setIsRemovingMember] = useState(false);

  // Invitations actions
  const [inviteEmail, setInviteEmail] = useState("");
  const [inviteRoleId, setInviteRoleId] = useState("");
  const [isSendingInvite, setIsSendingInvite] = useState(false);
  const [latestInviteTokenUrl, setLatestInviteTokenUrl] = useState<string | null>(null);

  // Teams actions
  const [newTeamName, setNewTeamName] = useState("");
  const [newTeamDesc, setNewTeamDesc] = useState("");
  const [isCreatingTeam, setIsCreatingTeam] = useState(false);
  const [selectedTeamId, setSelectedTeamId] = useState<string>("");
  const [selectedTeamDetail, setSelectedTeamDetail] = useState<Team | null>(null);
  const [editTeamName, setEditTeamName] = useState("");
  const [editTeamDesc, setEditTeamDesc] = useState("");
  const [teamMembers, setTeamMembers] = useState<TeamMembershipRecord[]>([]);
  const [isLoadingTeam, setIsLoadingTeam] = useState(false);
  const [teamAddUserId, setTeamAddUserId] = useState("");
  const [teamAddRoleId, setTeamAddRoleId] = useState("");

  // Roles actions
  const [newRoleName, setNewRoleName] = useState("");
  const [newRoleDesc, setNewRoleDesc] = useState("");
  const [newRoleScope, setNewRoleScope] = useState<RoleScope>("ORGANIZATION");
  const [isCreatingRole, setIsCreatingRole] = useState(false);
  const [editingRole, setEditingRole] = useState<RoleRecord | null>(null);
  const [editRoleName, setEditRoleName] = useState("");
  const [editRoleDesc, setEditRoleDesc] = useState("");
  const [editRoleScope, setEditRoleScope] = useState<RoleScope>("ORGANIZATION");
  const [customPermCodeByRole, setCustomPermCodeByRole] = useState<Record<string, string>>({});

  // Danger Zone actions
  const [transferTargetUserId, setTransferTargetUserId] = useState("");
  const [transferConfirmText, setTransferConfirmText] = useState("");
  const [isTransferring, setIsTransferring] = useState(false);
  const [showLeaveConfirm, setShowLeaveConfirm] = useState(false);
  const [isLeaving, setIsLeaving] = useState(false);
  const [pendingRevokeInvite, setPendingRevokeInvite] = useState<{ id: string; email: string } | null>(null);
  const [isRevokingInvite, setIsRevokingInvite] = useState(false);
  const [pendingDeleteTeam, setPendingDeleteTeam] = useState<{ id: string; name: string } | null>(null);
  const [isDeletingTeam, setIsDeletingTeam] = useState(false);

  const showToast = (msg: string) => {
    setNotice(msg);
    setError(null);
  };

  const orgId = !isPersonalWorkspace ? currentOrg?.id : undefined;

  const myRoleUpper = useMemo(
    () => (myMembership?.role || currentOrg?.role || "").toUpperCase(),
    [myMembership?.role, currentOrg?.role]
  );
  const isOwner = myRoleUpper === "OWNER";
  const isAdminOrOwner = isOwner || myRoleUpper === "ADMIN";

  const orgLoadSeqRef = useRef(0);
  const teamLoadSeqRef = useRef(0);

  // Immediately clear org-scoped state when switching organizations
  useEffect(() => {
    orgLoadSeqRef.current += 1;
    teamLoadSeqRef.current += 1;
    setMembers([]);
    setMyMembership(null);
    setInvitations([]);
    setTeams([]);
    setSelectedTeamId("");
    setSelectedTeamDetail(null);
    setTeamMembers([]);
    setRoles([]);
    setError(null);
  }, [orgId]);

  const loadOrgData = useCallback(async () => {
    if (!orgId) return;
    const seq = ++orgLoadSeqRef.current;
    setIsLoading(true);
    setError(null);

    const [membersRes, meRes, invitesRes, teamsRes, rolesRes] = await Promise.allSettled([
      apiClient.listOrganizationMembers<OrganizationMember[]>(orgId),
      apiClient.getMyOrganizationMembership<OrganizationMember>(orgId),
      apiClient.listOrganizationInvitations<OrganizationInvitation[]>(orgId),
      apiClient.listOrganizationTeams<Team[]>(orgId),
      apiClient.listOrganizationRoles<RoleRecord[]>(orgId),
    ]);

    if (seq !== orgLoadSeqRef.current) return;

    const failedFeeds: string[] = [];
    if (membersRes.status === "fulfilled" && Array.isArray(membersRes.value)) {
      setMembers(membersRes.value);
    } else {
      failedFeeds.push("members");
    }
    if (meRes.status === "fulfilled" && meRes.value) {
      setMyMembership(meRes.value);
    }
    if (invitesRes.status === "fulfilled" && Array.isArray(invitesRes.value)) {
      setInvitations(invitesRes.value);
    } else {
      setInvitations([]);
      failedFeeds.push("invitations");
    }
    if (teamsRes.status === "fulfilled" && Array.isArray(teamsRes.value)) {
      setTeams(teamsRes.value);
      setSelectedTeamId((prev) =>
        prev && teamsRes.value.some((t) => t.id === prev) ? prev : teamsRes.value[0]?.id || ""
      );
    } else {
      setTeams([]);
      setSelectedTeamId("");
      failedFeeds.push("teams");
    }
    if (rolesRes.status === "fulfilled" && Array.isArray(rolesRes.value)) {
      setRoles(rolesRes.value);
      const assignableDefault =
        rolesRes.value.find((r) => r.scope !== "TEAM" && r.name.toUpperCase() === "DEVELOPER") ||
        rolesRes.value.find((r) => r.scope !== "TEAM") ||
        rolesRes.value[0];
      if (assignableDefault) {
        setInviteRoleId((prev) => prev || assignableDefault.id);
      }
      const teamDefault = rolesRes.value.find((r) => r.scope === "TEAM");
      setTeamAddRoleId((prev) =>
        prev && rolesRes.value.some((r) => r.id === prev && r.scope === "TEAM")
          ? prev
          : teamDefault?.id || ""
      );
    } else {
      failedFeeds.push("roles");
    }

    if (failedFeeds.length > 0) {
      setError(`Unable to load organization ${failedFeeds.join(", ")}. Please retry.`);
    }

    setIsLoading(false);
  }, [orgId]);

  useEffect(() => {
    if (orgId && !isTenantLoading) {
      void loadOrgData();
    }
  }, [orgId, isTenantLoading, loadOrgData]);

  const loadSelectedTeamDetails = useCallback(
    async (teamId: string) => {
      if (!orgId || !teamId) {
        setSelectedTeamDetail(null);
        setTeamMembers([]);
        return;
      }
      const seq = ++teamLoadSeqRef.current;
      setIsLoadingTeam(true);
      try {
        const [teamInfo, memberList] = await Promise.all([
          apiClient.getOrganizationTeam<Team>(orgId, teamId),
          apiClient.listTeamMembers<TeamMembershipRecord[]>(orgId, teamId),
        ]);
        if (seq !== teamLoadSeqRef.current) return;
        setSelectedTeamDetail(teamInfo);
        setEditTeamName(teamInfo.name || "");
        setEditTeamDesc(teamInfo.description || "");
        setTeamMembers(Array.isArray(memberList) ? memberList : []);
      } catch (err) {
        if (seq === teamLoadSeqRef.current) {
          setError(formatUserError(err, "Failed to inspect selected team."));
        }
      } finally {
        if (seq === teamLoadSeqRef.current) {
          setIsLoadingTeam(false);
        }
      }
    },
    [orgId]
  );

  useEffect(() => {
    if (selectedTeamId) {
      void loadSelectedTeamDetails(selectedTeamId);
    } else {
      setSelectedTeamDetail(null);
      setTeamMembers([]);
    }
  }, [selectedTeamId, loadSelectedTeamDetails]);

  const orgMemberById = useMemo(() => {
    const map: Record<string, OrganizationMember> = {};
    for (const m of members) {
      map[m.userId] = m;
    }
    return map;
  }, [members]);

  const roleById = useMemo(() => {
    const map: Record<string, RoleRecord> = {};
    for (const r of roles) {
      map[r.id] = r;
    }
    return map;
  }, [roles]);

  const teamRoles = useMemo(() => roles.filter((r) => r.scope === "TEAM"), [roles]);

  // Member Handlers
  const handleAddExistingMember = async (e: React.FormEvent) => {
    e.preventDefault();
    const rawIdentifier = addMemberUserId.trim();
    if (!orgId || !rawIdentifier) return;
    const isUuid = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(rawIdentifier);
    const isEmail = /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(rawIdentifier);
    if (!isUuid && !isEmail) {
      setError("Enter a valid email address or User UUID.");
      return;
    }
    setIsAddingMember(true);
    setError(null);
    try {
      await apiClient.addOrganizationMember(
        orgId,
        isUuid
          ? { userId: rawIdentifier, role: addMemberRole }
          : { email: rawIdentifier.toLowerCase(), role: addMemberRole }
      );
      setAddMemberUserId("");
      showToast("Member added directly to organization.");
      await loadOrgData();
    } catch (err) {
      setError(formatUserError(err, "Failed to add member. Verify the email address or User UUID."));
    } finally {
      setIsAddingMember(false);
    }
  };

  const handleChangeMemberRole = async (targetUserId: string, role: string) => {
    if (!orgId) return;
    setError(null);
    try {
      await apiClient.changeOrganizationMemberRole(orgId, targetUserId, role);
      showToast(`Updated member role to ${role}.`);
      await loadOrgData();
    } catch (err) {
      setError(formatUserError(err, "Failed to change member role."));
    }
  };

  const handleConfirmRemoveMember = async () => {
    if (!orgId || !memberToRemove) return;
    setIsRemovingMember(true);
    setError(null);
    try {
      await apiClient.removeOrganizationMember(orgId, memberToRemove.userId);
      setMemberToRemove(null);
      showToast("Removed member from organization.");
      await loadOrgData();
    } catch (err) {
      setError(formatUserError(err, "Failed to remove member."));
    } finally {
      setIsRemovingMember(false);
    }
  };

  // Invitation Handlers
  const handleSendInvitation = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!orgId || !inviteEmail.trim() || !inviteRoleId) return;
    setIsSendingInvite(true);
    setError(null);
    try {
      const created = await apiClient.createOrganizationInvitation<OrganizationInvitation>(orgId, {
        email: inviteEmail.trim(),
        roleId: inviteRoleId,
      });
      setInviteEmail("");
      if (created?.token && typeof window !== "undefined") {
        setLatestInviteTokenUrl(
          `${window.location.origin}/invitations/accept?token=${encodeURIComponent(created.token)}`
        );
      } else {
        setLatestInviteTokenUrl(null);
      }
      showToast(`Invitation dispatched to ${created.email}.`);
      await loadOrgData();
    } catch (err) {
      setError(formatUserError(err, "Failed to create invitation."));
    } finally {
      setIsSendingInvite(false);
    }
  };

  const handleRevokeInvitation = async (invitationId: string) => {
    if (!orgId) return;
    setError(null);
    setIsRevokingInvite(true);
    try {
      await apiClient.revokeOrganizationInvitation(orgId, invitationId);
      setPendingRevokeInvite(null);
      showToast("Invitation revoked.");
      await loadOrgData();
    } catch (err) {
      setError(formatUserError(err, "Failed to revoke invitation."));
    } finally {
      setIsRevokingInvite(false);
    }
  };

  // Team Handlers
  const handleCreateTeam = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!orgId || !newTeamName.trim()) return;
    setIsCreatingTeam(true);
    setError(null);
    try {
      const created = await apiClient.createOrganizationTeam<Team>(orgId, {
        name: newTeamName.trim(),
        description: newTeamDesc.trim() || undefined,
      });
      setNewTeamName("");
      setNewTeamDesc("");
      showToast(`Team "${created.name}" created.`);
      await loadOrgData();
      if (created.id) setSelectedTeamId(created.id);
    } catch (err) {
      setError(formatUserError(err, "Failed to create team."));
    } finally {
      setIsCreatingTeam(false);
    }
  };

  const handleUpdateTeam = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!orgId || !selectedTeamId || !editTeamName.trim()) return;
    setError(null);
    try {
      await apiClient.updateOrganizationTeam(orgId, selectedTeamId, {
        name: editTeamName.trim(),
        description: editTeamDesc.trim(),
      });
      showToast("Team details updated.");
      await loadOrgData();
      await loadSelectedTeamDetails(selectedTeamId);
    } catch (err) {
      setError(formatUserError(err, "Failed to update team."));
    }
  };

  const handleDeleteTeam = async (teamId: string) => {
    if (!orgId) return;
    setError(null);
    setIsDeletingTeam(true);
    try {
      await apiClient.deleteOrganizationTeam(orgId, teamId);
      setPendingDeleteTeam(null);
      showToast("Team deleted.");
      if (selectedTeamId === teamId) setSelectedTeamId("");
      await loadOrgData();
    } catch (err) {
      setError(formatUserError(err, "Failed to delete team."));
    } finally {
      setIsDeletingTeam(false);
    }
  };

  const handleAddTeamMember = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!orgId || !selectedTeamId || !teamAddUserId || !teamAddRoleId) return;
    setError(null);
    try {
      await apiClient.addTeamMember(orgId, selectedTeamId, {
        userId: teamAddUserId,
        roleId: teamAddRoleId,
      });
      setTeamAddUserId("");
      showToast("Added member to team.");
      await loadSelectedTeamDetails(selectedTeamId);
    } catch (err) {
      setError(formatUserError(err, "Failed to add member to team."));
    }
  };

  const handleChangeTeamMemberRole = async (memberId: string, roleId: string) => {
    if (!orgId || !selectedTeamId) return;
    setError(null);
    try {
      await apiClient.changeTeamMemberRole(orgId, selectedTeamId, memberId, roleId);
      showToast("Team member role updated.");
      await loadSelectedTeamDetails(selectedTeamId);
    } catch (err) {
      setError(formatUserError(err, "Failed to update team member role."));
    }
  };

  const handleRemoveTeamMember = async (memberId: string) => {
    if (!orgId || !selectedTeamId) return;
    setError(null);
    try {
      await apiClient.removeTeamMember(orgId, selectedTeamId, memberId);
      showToast("Removed member from team.");
      await loadSelectedTeamDetails(selectedTeamId);
    } catch (err) {
      setError(formatUserError(err, "Failed to remove member from team."));
    }
  };

  // Role Handlers
  const handleCreateRole = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!orgId || !newRoleName.trim()) return;
    setIsCreatingRole(true);
    setError(null);
    try {
      await apiClient.createOrganizationRole(orgId, {
        name: newRoleName.trim(),
        description: newRoleDesc.trim() || undefined,
        scope: newRoleScope,
      });
      setNewRoleName("");
      setNewRoleDesc("");
      showToast("Custom role created.");
      await loadOrgData();
    } catch (err) {
      setError(formatUserError(err, "Failed to create custom role."));
    } finally {
      setIsCreatingRole(false);
    }
  };

  const handleSaveRoleEdit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!orgId || !editingRole || !editRoleName.trim()) return;
    setError(null);
    try {
      await apiClient.updateOrganizationRole(orgId, editingRole.id, {
        name: editRoleName.trim(),
        description: editRoleDesc.trim(),
        scope: editRoleScope,
      });
      setEditingRole(null);
      showToast("Role updated.");
      await loadOrgData();
    } catch (err) {
      setError(formatUserError(err, "Failed to update role."));
    }
  };

  const handleDeleteRole = async (roleId: string) => {
    if (!orgId) return;
    setError(null);
    try {
      await apiClient.deleteOrganizationRole(orgId, roleId);
      showToast("Custom role deleted.");
      await loadOrgData();
    } catch (err) {
      setError(formatUserError(err, "Failed to delete role."));
    }
  };

  const handleTogglePermission = async (role: RoleRecord, permCode: string, assigned: boolean) => {
    if (!orgId) return;
    setError(null);
    try {
      if (assigned) {
        await apiClient.removeRolePermission(orgId, role.id, permCode);
        showToast(`Removed ${permCode} from ${role.name}.`);
      } else {
        await apiClient.assignRolePermission(orgId, role.id, permCode);
        showToast(`Assigned ${permCode} to ${role.name}.`);
      }
      await loadOrgData();
    } catch (err) {
      setError(formatUserError(err, "Failed to modify role permissions."));
    }
  };

  // Lifecycle Handlers
  const handleTransferOwnership = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!orgId || !currentOrg || !transferTargetUserId) return;
    if (transferConfirmText.trim() !== currentOrg.name) {
      setError(`Type "${currentOrg.name}" exactly to confirm ownership transfer.`);
      return;
    }
    setIsTransferring(true);
    setError(null);
    try {
      await apiClient.transferOrganizationOwnership(orgId, transferTargetUserId);
      setTransferTargetUserId("");
      setTransferConfirmText("");
      showToast("Organization ownership transferred.");
      await Promise.all([loadOrgData(), refreshOrganizations()]);
    } catch (err) {
      setError(formatUserError(err, "Failed to transfer organization ownership."));
    } finally {
      setIsTransferring(false);
    }
  };

  const handleLeaveOrganization = async () => {
    if (!orgId) return;
    setIsLeaving(true);
    setError(null);
    try {
      await apiClient.leaveOrganization(orgId);
      setShowLeaveConfirm(false);
      await refreshOrganizations();
      await switchToPersonalWorkspace();
      showToast("Left organization and switched to Personal Workspace.");
    } catch (err) {
      setError(formatUserError(err, "Failed to leave organization."));
    } finally {
      setIsLeaving(false);
    }
  };

  if (isTenantLoading) {
    return (
      <div className="flex items-center justify-center py-20 text-xs font-mono text-zinc-400">
        <Loader2 className="h-4 w-4 animate-spin mr-2" />
        Loading workspace governance...
      </div>
    );
  }

  if (isPersonalWorkspace || !orgId || !currentOrg) {
    return (
      <div className="space-y-4">
        <div className="border-b border-[#1C1C21] pb-4">
          <div className="flex items-center gap-2">
            <Users className="h-4 w-4 text-zinc-300" />
            <h1 className="text-lg font-semibold tracking-tight text-zinc-100">Team &amp; Organization Governance</h1>
          </div>
          <p className="text-xs text-zinc-400 mt-1">
            Manage organization members, email invitations, teams, custom RBAC permissions, and lifecycle actions.
          </p>
        </div>
        <Card className="border-[#1C1C21] bg-[#0E0E11] p-6">
          <div className="flex items-start gap-3">
            <Building2 className="h-5 w-5 text-zinc-400 shrink-0 mt-0.5" />
            <div className="space-y-1.5">
              <h2 className="text-sm font-semibold text-zinc-100">Personal Workspace Active</h2>
              <p className="text-xs text-zinc-400">
                Organization members, invitations, teams, and custom RBAC roles are scoped to Organization Workspaces.
                Switch to an organization or create one from the workspace switcher in the top-left sidebar.
              </p>
            </div>
          </div>
        </Card>
      </div>
    );
  }

  return (
    <div className="space-y-5">
      {/* Header */}
      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3 border-b border-[#1C1C21] pb-4">
        <div>
          <div className="flex items-center gap-2 flex-wrap">
            <Building2 className="h-4 w-4 text-zinc-300" />
            <h1 className="text-lg font-semibold tracking-tight text-zinc-100">
              {currentOrg.name} — Team &amp; Organization
            </h1>
            <Badge variant="outline" className="text-[10px] font-mono text-zinc-300 border-[#26262C]">
              Your Role: {myMembership?.role || currentOrg.role || "MEMBER"}
            </Badge>
          </div>
          <p className="text-xs text-zinc-400 mt-1">
            Govern organization memberships, invitations, engineering teams, fine-grained RBAC roles, and ownership.
          </p>
        </div>

        <Button
          variant="outline"
          size="sm"
          onClick={() => loadOrgData()}
          disabled={isLoading}
          className="h-8 text-xs gap-1.5 border-[#26262C] bg-[#141418] text-zinc-300"
        >
          <RefreshCw className={`h-3.5 w-3.5 ${isLoading ? "animate-spin" : ""}`} />
          Refresh
        </Button>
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

      {/* Navigation Tabs */}
      <div className="flex flex-wrap items-center gap-1.5 border-b border-[#1C1C21] pb-2">
        {[
          { id: "members" as OrgTab, label: `Members (${members.length})` },
          { id: "invitations" as OrgTab, label: `Invitations (${invitations.length})` },
          { id: "teams" as OrgTab, label: `Teams (${teams.length})` },
          { id: "roles" as OrgTab, label: `Roles & Permissions (${roles.length})` },
          { id: "danger" as OrgTab, label: "Danger Zone" },
        ].map((tab) => (
          <Button
            key={tab.id}
            type="button"
            size="sm"
            variant={activeTab === tab.id ? "default" : "outline"}
            onClick={() => setActiveTab(tab.id)}
            className="h-7 text-xs"
          >
            {tab.label}
          </Button>
        ))}
      </div>

      {/* TAB 1: MEMBERS */}
      {activeTab === "members" && (
        <div className="space-y-4">
          {isOwner && (
            <Card className="border-[#1C1C21] bg-[#0E0E11]">
              <CardHeader className="pb-3">
                <CardTitle className="text-sm text-zinc-100 flex items-center gap-2">
                  <UserPlus className="h-4 w-4 text-zinc-400" />
                  Add Existing User Directly
                </CardTitle>
                <CardDescription className="text-xs text-zinc-400">
                  Attach an existing ForgeAI account by email address or User UUID and assign an organization role. For users without an account yet, use the Invitations tab.
                </CardDescription>
              </CardHeader>
              <CardContent>
                <form onSubmit={handleAddExistingMember} className="grid grid-cols-1 sm:grid-cols-4 gap-2">
                  <div className="sm:col-span-2">
                    <label htmlFor="add-member-identifier" className="sr-only">
                      Email address or User UUID
                    </label>
                    <Input
                      id="add-member-identifier"
                      placeholder="Email (e.g. dev@company.com) or User UUID"
                      value={addMemberUserId}
                      onChange={(e) => setAddMemberUserId(e.target.value)}
                      className="h-8 text-xs font-mono"
                      required
                    />
                  </div>
                  <select
                    aria-label="Member Role"
                    value={addMemberRole}
                    onChange={(e) => setAddMemberRole(e.target.value)}
                    className="h-8 rounded-md border border-[#26262C] bg-[#09090B] px-2.5 text-xs text-zinc-200"
                  >
                    {["ADMIN", "MAINTAINER", "DEVELOPER", "VIEWER"].map((r) => (
                      <option key={r} value={r}>
                        {r}
                      </option>
                    ))}
                  </select>
                  <Button
                    type="submit"
                    size="sm"
                    disabled={isAddingMember || !addMemberUserId.trim()}
                    className="h-8 text-xs bg-zinc-100 hover:bg-zinc-200 text-zinc-900"
                  >
                    {isAddingMember ? "Adding..." : "Add Member"}
                  </Button>
                </form>
              </CardContent>
            </Card>
          )}

          <Card className="border-[#1C1C21] bg-[#0E0E11] p-4 space-y-3">
            <div className="flex items-center justify-between border-b border-[#1C1C21] pb-2">
              <div className="flex items-center gap-2">
                <UserCheck className="h-4 w-4 text-zinc-400" />
                <h2 className="text-xs font-semibold text-zinc-200">Organization Roster</h2>
              </div>
              <span className="text-[11px] font-mono text-zinc-500">{members.length} members</span>
            </div>

            <div className="divide-y divide-[#1C1C21]">
              {members.map((m) => {
                const isSelf = user?.id === m.userId;
                const isTargetOwner = m.role.toUpperCase() === "OWNER";
                return (
                  <div key={m.membershipId || m.userId} className="flex flex-col sm:flex-row sm:items-center justify-between gap-2 py-2.5 text-xs">
                    <div className="space-y-0.5">
                      <div className="flex items-center gap-2 flex-wrap">
                        <span className="font-semibold text-zinc-200">{m.username || m.email}</span>
                        {isSelf && (
                          <Badge variant="outline" className="text-[10px] font-mono border-zinc-700 text-zinc-300">
                            You
                          </Badge>
                        )}
                        <Badge variant="outline" className="text-[10px] font-mono border-[#26262C] text-zinc-400">
                          {m.status}
                        </Badge>
                      </div>
                      <div className="text-[11px] text-zinc-400 font-mono">
                        {m.email} · {m.userId}
                      </div>
                    </div>

                    <div className="flex items-center gap-2">
                      {isOwner && !isTargetOwner ? (
                        <select
                          aria-label={`Role for ${m.username}`}
                          value={m.role.toUpperCase()}
                          onChange={(e) => void handleChangeMemberRole(m.userId, e.target.value)}
                          className="h-7 rounded border border-[#26262C] bg-[#141418] px-2 text-xs text-zinc-200 font-mono"
                        >
                          {["ADMIN", "MAINTAINER", "DEVELOPER", "VIEWER"].map((roleOpt) => (
                            <option key={roleOpt} value={roleOpt}>
                              {roleOpt}
                            </option>
                          ))}
                        </select>
                      ) : (
                        <Badge variant="outline" className="font-mono text-[10px] border-[#26262C] text-zinc-300">
                          {m.role}
                        </Badge>
                      )}

                      {isOwner && !isTargetOwner && !isSelf && (
                        <Button
                          variant="ghost"
                          size="sm"
                          onClick={() => setMemberToRemove(m)}
                          aria-label={`Remove ${m.username || m.email} from organization`}
                          className="h-7 px-2 text-xs text-zinc-400 hover:text-rose-400 hover:bg-rose-950/20"
                          title="Remove member from organization"
                        >
                          <Trash2 className="h-3.5 w-3.5" />
                        </Button>
                      )}
                    </div>
                  </div>
                );
              })}
            </div>
          </Card>
        </div>
      )}

      {/* TAB 2: INVITATIONS */}
      {activeTab === "invitations" && (
        <div className="space-y-4">
          <Card className="border-[#1C1C21] bg-[#0E0E11]">
            <CardHeader className="pb-3">
              <CardTitle className="text-sm text-zinc-100 flex items-center gap-2">
                <MailPlus className="h-4 w-4 text-zinc-400" />
                Invite User by Email
              </CardTitle>
              <CardDescription className="text-xs text-zinc-400">
                Send an organization invitation tied to a specific role. Recipients accept via `/invitations/accept`.
              </CardDescription>
            </CardHeader>
            <CardContent className="space-y-3">
              <form onSubmit={handleSendInvitation} className="grid grid-cols-1 sm:grid-cols-4 gap-2">
                <Input
                  type="email"
                  placeholder="teammate@company.com"
                  value={inviteEmail}
                  onChange={(e) => setInviteEmail(e.target.value)}
                  className="sm:col-span-2 h-8 text-xs"
                  required
                />
                <select
                  aria-label="Invitation Role"
                  value={inviteRoleId}
                  onChange={(e) => setInviteRoleId(e.target.value)}
                  className="h-8 rounded-md border border-[#26262C] bg-[#09090B] px-2.5 text-xs text-zinc-200"
                  required
                >
                  {roles
                    .filter((r) => r.scope !== "TEAM")
                    .map((r) => (
                      <option key={r.id} value={r.id}>
                        {r.name} ({r.scope})
                      </option>
                    ))}
                </select>
                <Button
                  type="submit"
                  size="sm"
                  disabled={isSendingInvite || !inviteEmail.trim() || !inviteRoleId}
                  className="h-8 text-xs bg-zinc-100 hover:bg-zinc-200 text-zinc-900"
                >
                  {isSendingInvite ? "Sending..." : "Send Invitation"}
                </Button>
              </form>

              {latestInviteTokenUrl && (
                <div className="p-2.5 rounded border border-[#26262C] bg-[#141418] flex items-center justify-between gap-2 text-xs">
                  <span className="font-mono text-[11px] text-zinc-300 truncate">{latestInviteTokenUrl}</span>
                  <Button
                    variant="outline"
                    size="sm"
                    onClick={() => {
                      if (!navigator.clipboard?.writeText) {
                        setError("Clipboard API is unavailable in this browser.");
                        return;
                      }
                      void navigator.clipboard
                        .writeText(latestInviteTokenUrl)
                        .then(() => showToast("Copied invitation acceptance URL."))
                        .catch(() => setError("Unable to copy invitation link to clipboard."));
                    }}
                    className="h-7 text-[11px] gap-1 shrink-0 border-[#26262C]"
                  >
                    <Copy className="h-3 w-3" />
                    Copy Link
                  </Button>
                </div>
              )}
            </CardContent>
          </Card>

          <Card className="border-[#1C1C21] bg-[#0E0E11] p-4 space-y-3">
            <h2 className="text-xs font-semibold text-zinc-200 border-b border-[#1C1C21] pb-2">
              Pending &amp; Recent Invitations
            </h2>
            {invitations.length === 0 ? (
              <div className="text-xs text-zinc-500 py-4 text-center">No invitations found for this organization.</div>
            ) : (
              <div className="divide-y divide-[#1C1C21]">
                {invitations.map((inv) => {
                  const roleName = roleById[inv.roleId]?.name || inv.roleId.slice(0, 8);
                  return (
                    <div key={inv.id} className="flex flex-col sm:flex-row sm:items-center justify-between gap-2 py-2.5 text-xs">
                      <div className="space-y-0.5">
                        <div className="flex items-center gap-2">
                          <span className="font-medium text-zinc-200">{inv.email}</span>
                          <Badge variant="outline" className="text-[10px] font-mono border-[#26262C] text-zinc-300">
                            {roleName}
                          </Badge>
                          <Badge variant="outline" className="text-[10px] font-mono border-[#26262C] text-amber-300">
                            {inv.status}
                          </Badge>
                        </div>
                        <div className="text-[11px] font-mono text-zinc-400">
                          Expires{" "}
                          {inv.expiresAt && Number.isFinite(Date.parse(inv.expiresAt))
                            ? new Date(inv.expiresAt).toLocaleString()
                            : "Unknown"}
                        </div>
                      </div>
                      <div className="flex items-center gap-2">
                        {inv.status === "PENDING" && (
                          <Button
                            variant="outline"
                            size="sm"
                            onClick={() => setPendingRevokeInvite({ id: inv.id, email: inv.email })}
                            className="h-7 text-xs border-rose-900/60 text-rose-300 hover:bg-rose-950/30"
                          >
                            Revoke
                          </Button>
                        )}
                      </div>
                    </div>
                  );
                })}
              </div>
            )}
          </Card>
        </div>
      )}

      {/* TAB 3: TEAMS */}
      {activeTab === "teams" && (
        <div className="grid grid-cols-1 lg:grid-cols-12 gap-4">
          <div className="lg:col-span-5 space-y-4">
            <Card className="border-[#1C1C21] bg-[#0E0E11] p-4 space-y-3">
              <h2 className="text-xs font-semibold text-zinc-200 flex items-center gap-2">
                <Plus className="h-3.5 w-3.5 text-zinc-400" />
                Create Team
              </h2>
              <form onSubmit={handleCreateTeam} className="space-y-2">
                <Input
                  placeholder="Team name (e.g. Platform Security)"
                  value={newTeamName}
                  onChange={(e) => setNewTeamName(e.target.value)}
                  className="h-8 text-xs"
                  required
                />
                <Input
                  placeholder="Optional description"
                  value={newTeamDesc}
                  onChange={(e) => setNewTeamDesc(e.target.value)}
                  className="h-8 text-xs"
                />
                <Button
                  type="submit"
                  size="sm"
                  disabled={isCreatingTeam || !newTeamName.trim()}
                  className="h-8 text-xs bg-zinc-100 hover:bg-zinc-200 text-zinc-900"
                >
                  {isCreatingTeam ? "Creating..." : "Create Team"}
                </Button>
              </form>
            </Card>

            <Card className="border-[#1C1C21] bg-[#0E0E11] p-4 space-y-2">
              <h2 className="text-xs font-semibold text-zinc-200 border-b border-[#1C1C21] pb-2">
                Organization Teams
              </h2>
              {teams.length === 0 ? (
                <div className="text-xs text-zinc-500 py-4 text-center">No teams created yet.</div>
              ) : (
                <div className="space-y-1.5">
                  {teams.map((t) => (
                    <div
                      key={t.id}
                      className={`flex items-center justify-between gap-2 rounded-md border transition-colors ${
                        selectedTeamId === t.id
                          ? "border-zinc-500 bg-[#141418]"
                          : "border-[#1C1C21] bg-[#09090B] hover:border-[#26262C]"
                      }`}
                    >
                      <button
                        type="button"
                        onClick={() => setSelectedTeamId(t.id)}
                        className="flex-1 min-w-0 p-2.5 text-left rounded-l-md focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-zinc-400 cursor-pointer"
                      >
                        <div className="text-xs font-semibold text-zinc-100 truncate">{t.name}</div>
                        <div className="text-[11px] text-zinc-400 truncate">{t.description || "No description"}</div>
                      </button>
                      <Button
                        type="button"
                        variant="ghost"
                        size="sm"
                        onClick={() => setPendingDeleteTeam({ id: t.id, name: t.name })}
                        className="h-7 px-2 mr-1.5 text-zinc-400 hover:text-rose-300 shrink-0"
                        aria-label={`Delete team ${t.name}`}
                        title="Delete team"
                      >
                        <Trash2 className="h-3.5 w-3.5" />
                      </Button>
                    </div>
                  ))}
                </div>
              )}
            </Card>
          </div>

          <div className="lg:col-span-7">
            <Card className="border-[#1C1C21] bg-[#0E0E11] p-4 space-y-4">
              {isLoadingTeam ? (
                <div className="flex items-center gap-2 text-xs text-zinc-400 py-8 justify-center">
                  <Loader2 className="h-4 w-4 animate-spin" />
                  Loading team details...
                </div>
              ) : !selectedTeamDetail ? (
                <div className="text-xs text-zinc-500 py-8 text-center">
                  Select a team to edit details and manage team membership.
                </div>
              ) : (
                <>
                  <form onSubmit={handleUpdateTeam} className="space-y-2 border-b border-[#1C1C21] pb-4">
                    <div className="flex items-center justify-between">
                      <h3 className="text-xs font-semibold text-zinc-200">Team Settings</h3>
                      <span className="font-mono text-[10px] text-zinc-500">{selectedTeamDetail.id}</span>
                    </div>
                    <div className="grid grid-cols-1 sm:grid-cols-2 gap-2">
                      <Input
                        value={editTeamName}
                        onChange={(e) => setEditTeamName(e.target.value)}
                        placeholder="Team name"
                        className="h-8 text-xs"
                        required
                      />
                      <Input
                        value={editTeamDesc}
                        onChange={(e) => setEditTeamDesc(e.target.value)}
                        placeholder="Description"
                        className="h-8 text-xs"
                      />
                    </div>
                    <Button type="submit" size="sm" variant="outline" className="h-7 text-xs border-[#26262C]">
                      Save Team Changes
                    </Button>
                  </form>

                  <div className="space-y-3">
                    <h3 className="text-xs font-semibold text-zinc-200">Team Members ({teamMembers.length})</h3>
                    <form onSubmit={handleAddTeamMember} className="grid grid-cols-1 sm:grid-cols-3 gap-2">
                      <select
                        aria-label="Select Org Member for Team"
                        value={teamAddUserId}
                        onChange={(e) => setTeamAddUserId(e.target.value)}
                        className="h-8 rounded-md border border-[#26262C] bg-[#09090B] px-2 text-xs text-zinc-200"
                        required
                      >
                        <option value="">Select org member...</option>
                        {members.map((m) => (
                          <option key={m.userId} value={m.userId}>
                            {m.username || m.email} ({m.role})
                          </option>
                        ))}
                      </select>
                      <select
                        aria-label="Team Member Role"
                        value={teamAddRoleId}
                        onChange={(e) => setTeamAddRoleId(e.target.value)}
                        className="h-8 rounded-md border border-[#26262C] bg-[#09090B] px-2 text-xs text-zinc-200"
                        required
                      >
                        {teamRoles.length === 0 ? (
                          <option value="">No TEAM-scoped roles available</option>
                        ) : (
                          teamRoles.map((r) => (
                            <option key={r.id} value={r.id}>
                              {r.name}
                            </option>
                          ))
                        )}
                      </select>
                      <Button
                        type="submit"
                        size="sm"
                        disabled={teamRoles.length === 0}
                        className="h-8 text-xs bg-zinc-100 text-zinc-900 hover:bg-zinc-200"
                      >
                        Add to Team
                      </Button>
                    </form>

                    <div className="divide-y divide-[#1C1C21]">
                      {teamMembers.map((tm) => {
                        const orgMember = orgMemberById[tm.userId];
                        const displayName = orgMember ? `${orgMember.username} (${orgMember.email})` : tm.userId;
                        return (
                          <div key={tm.id} className="flex items-center justify-between gap-2 py-2 text-xs">
                            <div>
                              <div className="font-medium text-zinc-200">{displayName}</div>
                              <div className="text-[10px] font-mono text-zinc-500">Status: {tm.status}</div>
                            </div>
                            <div className="flex items-center gap-2">
                              <select
                                aria-label={`Team role for ${displayName}`}
                                value={tm.roleId}
                                onChange={(e) => void handleChangeTeamMemberRole(tm.userId, e.target.value)}
                                className="h-7 rounded border border-[#26262C] bg-[#141418] px-2 text-xs text-zinc-200 font-mono"
                              >
                                {teamRoles.map((r) => (
                                  <option key={r.id} value={r.id}>
                                    {r.name}
                                  </option>
                                ))}
                              </select>
                              <Button
                                variant="ghost"
                                size="sm"
                                onClick={() => void handleRemoveTeamMember(tm.userId)}
                                aria-label={`Remove ${displayName} from team`}
                                title="Remove member from team"
                                className="h-7 px-2 text-zinc-400 hover:text-rose-400"
                              >
                                <Trash2 className="h-3.5 w-3.5" />
                              </Button>
                            </div>
                          </div>
                        );
                      })}
                    </div>
                  </div>
                </>
              )}
            </Card>
          </div>
        </div>
      )}

      {/* TAB 4: ROLES & PERMISSIONS */}
      {activeTab === "roles" && (
        <div className="space-y-4">
          <Card className="border-[#1C1C21] bg-[#0E0E11] p-4 space-y-3">
            <h2 className="text-xs font-semibold text-zinc-200 flex items-center gap-2">
              <KeyRound className="h-3.5 w-3.5 text-zinc-400" />
              Create Custom Role
            </h2>
            <form onSubmit={handleCreateRole} className="grid grid-cols-1 sm:grid-cols-4 gap-2">
              <Input
                placeholder="Role name (e.g. RELEASE_MANAGER)"
                value={newRoleName}
                onChange={(e) => setNewRoleName(e.target.value)}
                className="h-8 text-xs"
                required
              />
              <Input
                placeholder="Description"
                value={newRoleDesc}
                onChange={(e) => setNewRoleDesc(e.target.value)}
                className="h-8 text-xs"
              />
              <select
                aria-label="Role Scope"
                value={newRoleScope}
                onChange={(e) => setNewRoleScope(e.target.value as RoleScope)}
                className="h-8 rounded-md border border-[#26262C] bg-[#09090B] px-2 text-xs text-zinc-200"
              >
                <option value="ORGANIZATION">ORGANIZATION</option>
                <option value="TEAM">TEAM</option>
              </select>
              <Button
                type="submit"
                size="sm"
                disabled={isCreatingRole || !newRoleName.trim()}
                className="h-8 text-xs bg-zinc-100 hover:bg-zinc-200 text-zinc-900"
              >
                {isCreatingRole ? "Creating..." : "Create Role"}
              </Button>
            </form>
          </Card>

          <div className="space-y-3">
            {roles.map((role) => {
              const assignedCodes = new Set((role.permissions || []).map((p) => p.code));
              const isEditingThis = editingRole?.id === role.id;
              return (
                <Card key={role.id} className="border-[#1C1C21] bg-[#0E0E11] p-4 space-y-3">
                  <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-2">
                    <div>
                      <div className="flex items-center gap-2 flex-wrap">
                        <Shield className="h-3.5 w-3.5 text-zinc-400" />
                        <span className="text-sm font-semibold text-zinc-100">{role.name}</span>
                        <Badge variant="outline" className="text-[10px] font-mono border-[#26262C] text-zinc-400">
                          {role.scope}
                        </Badge>
                        {role.systemDefined && (
                          <Badge variant="outline" className="text-[10px] font-mono border-sky-900/60 text-sky-300">
                            System Defined
                          </Badge>
                        )}
                      </div>
                      {role.description && (
                        <p className="text-xs text-zinc-400 mt-0.5">{role.description}</p>
                      )}
                    </div>

                    {!role.systemDefined && (
                      <div className="flex items-center gap-2">
                        <Button
                          variant="outline"
                          size="sm"
                          onClick={() => {
                            setEditingRole(role);
                            setEditRoleName(role.name);
                            setEditRoleDesc(role.description || "");
                            setEditRoleScope(role.scope);
                          }}
                          className="h-7 text-xs border-[#26262C]"
                        >
                          Edit Role
                        </Button>
                        <Button
                          variant="outline"
                          size="sm"
                          onClick={() => void handleDeleteRole(role.id)}
                          className="h-7 text-xs border-rose-900/60 text-rose-300 hover:bg-rose-950/30"
                        >
                          Delete
                        </Button>
                      </div>
                    )}
                  </div>

                  {isEditingThis && (
                    <form onSubmit={handleSaveRoleEdit} className="grid grid-cols-1 sm:grid-cols-4 gap-2 p-3 rounded border border-[#26262C] bg-[#141418]">
                      <Input
                        value={editRoleName}
                        onChange={(e) => setEditRoleName(e.target.value)}
                        placeholder="Role name"
                        className="h-7 text-xs"
                        required
                      />
                      <Input
                        value={editRoleDesc}
                        onChange={(e) => setEditRoleDesc(e.target.value)}
                        placeholder="Description"
                        className="h-7 text-xs"
                      />
                      <select
                        aria-label="Edit role scope"
                        value={editRoleScope}
                        onChange={(e) => setEditRoleScope(e.target.value as RoleScope)}
                        className="h-7 rounded border border-[#26262C] bg-[#09090B] px-2 text-xs text-zinc-200"
                      >
                        <option value="ORGANIZATION">ORGANIZATION</option>
                        <option value="TEAM">TEAM</option>
                      </select>
                      <div className="flex items-center gap-1.5">
                        <Button type="submit" size="sm" className="h-7 text-xs bg-zinc-100 text-zinc-900">
                          Save
                        </Button>
                        <Button
                          type="button"
                          variant="outline"
                          size="sm"
                          onClick={() => setEditingRole(null)}
                          className="h-7 text-xs border-[#26262C]"
                        >
                          Cancel
                        </Button>
                      </div>
                    </form>
                  )}

                  <div className="space-y-2 pt-2 border-t border-[#1C1C21]">
                    <div className="text-[11px] font-mono text-zinc-500">
                      Permissions ({assignedCodes.size} assigned)
                    </div>
                    <div className="flex flex-wrap gap-1.5">
                      {PERMISSION_CATALOG.map((perm) => {
                        const isAssigned = assignedCodes.has(perm.code);
                        return (
                          <button
                            key={perm.code}
                            type="button"
                            disabled={role.systemDefined}
                            onClick={() => void handleTogglePermission(role, perm.code, isAssigned)}
                            className={`px-2 py-1 rounded text-[11px] font-mono border transition-colors ${
                              isAssigned
                                ? "bg-emerald-950/30 border-emerald-800/70 text-emerald-300"
                                : "bg-[#141418] border-[#26262C] text-zinc-400 hover:text-zinc-200"
                            } ${role.systemDefined ? "opacity-75 cursor-default" : "cursor-pointer"}`}
                          >
                            {perm.code}
                          </button>
                        );
                      })}
                    </div>

                    {!role.systemDefined && (
                      <div className="flex items-center gap-2 pt-1 max-w-sm">
                        <Input
                          placeholder="Custom permission code..."
                          value={customPermCodeByRole[role.id] || ""}
                          onChange={(e) =>
                            setCustomPermCodeByRole((prev) => ({ ...prev, [role.id]: e.target.value }))
                          }
                          className="h-7 text-xs font-mono"
                        />
                        <Button
                          type="button"
                          variant="outline"
                          size="sm"
                          onClick={() => {
                            const code = (customPermCodeByRole[role.id] || "").trim().toUpperCase();
                            if (!code) return;
                            void handleTogglePermission(role, code, assignedCodes.has(code));
                            setCustomPermCodeByRole((prev) => ({ ...prev, [role.id]: "" }));
                          }}
                          className="h-7 text-xs border-[#26262C]"
                        >
                          Assign
                        </Button>
                      </div>
                    )}
                  </div>
                </Card>
              );
            })}
          </div>
        </div>
      )}

      {/* TAB 5: DANGER ZONE */}
      {activeTab === "danger" && (
        <div className="space-y-4">
          {isOwner && (
            <Card className="border-amber-900/60 bg-[#0E0E11] p-4 space-y-3">
              <div className="flex items-center gap-2 text-amber-300">
                <ShieldAlert className="h-4 w-4" />
                <h2 className="text-sm font-semibold">Transfer Organization Ownership</h2>
              </div>
              <p className="text-xs text-zinc-400">
                Transfer full organization ownership to another active member. Your role will be downgraded according to backend policy.
              </p>
              <form onSubmit={handleTransferOwnership} className="grid grid-cols-1 sm:grid-cols-3 gap-2">
                <select
                  aria-label="New Owner Member"
                  value={transferTargetUserId}
                  onChange={(e) => setTransferTargetUserId(e.target.value)}
                  className="h-8 rounded-md border border-[#26262C] bg-[#09090B] px-2 text-xs text-zinc-200"
                  required
                >
                  <option value="">Select new owner...</option>
                  {members
                    .filter((m) => m.userId !== user?.id)
                    .map((m) => (
                      <option key={m.userId} value={m.userId}>
                        {m.username || m.email} ({m.role})
                      </option>
                    ))}
                </select>
                <Input
                  placeholder={`Type "${currentOrg.name}" to confirm`}
                  value={transferConfirmText}
                  onChange={(e) => setTransferConfirmText(e.target.value)}
                  className="h-8 text-xs"
                  required
                />
                <Button
                  type="submit"
                  variant="destructive"
                  size="sm"
                  disabled={isTransferring || !transferTargetUserId}
                  className="h-8 text-xs"
                >
                  {isTransferring ? "Transferring..." : "Transfer Ownership"}
                </Button>
              </form>
            </Card>
          )}

          <Card className="border-rose-900/60 bg-[#0E0E11] p-4 space-y-3">
            <h2 className="text-sm font-semibold text-rose-300">Leave Organization</h2>
            <p className="text-xs text-zinc-400">
              Remove yourself from {currentOrg.name}. Active sole owners must transfer ownership first.
            </p>
            <Button
              type="button"
              variant="outline"
              size="sm"
              onClick={() => setShowLeaveConfirm(true)}
              className="h-8 text-xs border-rose-900/60 text-rose-300 hover:bg-rose-950/30"
            >
              Leave {currentOrg.name}
            </Button>
          </Card>
        </div>
      )}

      {/* Remove Member Confirmation Dialog */}
      <Dialog open={!!memberToRemove} onOpenChange={(open) => !open && setMemberToRemove(null)}>
        <DialogHeader>
          <div className="flex items-center justify-between w-full">
            <DialogTitle>Remove Organization Member</DialogTitle>
            <DialogClose onClose={() => setMemberToRemove(null)} />
          </div>
          <DialogDescription>
            Remove <strong>{memberToRemove?.username || memberToRemove?.email}</strong> from{" "}
            <strong>{currentOrg.name}</strong>? They will lose access to all organization workspaces and repositories.
          </DialogDescription>
        </DialogHeader>
        <DialogFooter>
          <Button variant="outline" size="sm" onClick={() => setMemberToRemove(null)} className="h-8 text-xs border-[#26262C]">
            Cancel
          </Button>
          <Button
            variant="destructive"
            size="sm"
            disabled={isRemovingMember}
            onClick={() => void handleConfirmRemoveMember()}
            className="h-8 text-xs"
          >
            {isRemovingMember ? "Removing..." : "Remove Member"}
          </Button>
        </DialogFooter>
      </Dialog>

      {/* Leave Org Confirmation Dialog */}
      <Dialog open={showLeaveConfirm} onOpenChange={setShowLeaveConfirm}>
        <DialogHeader>
          <div className="flex items-center justify-between w-full">
            <DialogTitle>Leave Organization</DialogTitle>
            <DialogClose onClose={() => setShowLeaveConfirm(false)} />
          </div>
          <DialogDescription>
            Are you sure you want to leave <strong>{currentOrg.name}</strong>?
          </DialogDescription>
        </DialogHeader>
        <DialogFooter>
          <Button variant="outline" size="sm" onClick={() => setShowLeaveConfirm(false)} className="h-8 text-xs border-[#26262C]">
            Cancel
          </Button>
          <Button
            variant="destructive"
            size="sm"
            disabled={isLeaving}
            onClick={() => void handleLeaveOrganization()}
            className="h-8 text-xs"
          >
            {isLeaving ? "Leaving..." : "Confirm Leave"}
          </Button>
        </DialogFooter>
      </Dialog>

      <ConfirmDialog
        open={Boolean(pendingRevokeInvite)}
        onOpenChange={(open) => {
          if (!open && !isRevokingInvite) setPendingRevokeInvite(null);
        }}
        onConfirm={async () => {
          if (!pendingRevokeInvite) return;
          await handleRevokeInvitation(pendingRevokeInvite.id);
        }}
        title="Revoke invitation?"
        description={
          pendingRevokeInvite
            ? `Revoke the pending invitation for ${pendingRevokeInvite.email}? The invite link will stop working immediately.`
            : ""
        }
        confirmLabel="Revoke invitation"
        variant="destructive"
        isPending={isRevokingInvite}
      />

      <ConfirmDialog
        open={Boolean(pendingDeleteTeam)}
        onOpenChange={(open) => {
          if (!open && !isDeletingTeam) setPendingDeleteTeam(null);
        }}
        onConfirm={async () => {
          if (!pendingDeleteTeam) return;
          await handleDeleteTeam(pendingDeleteTeam.id);
        }}
        title="Delete team?"
        description={
          pendingDeleteTeam
            ? `Delete team "${pendingDeleteTeam.name}"? Team membership assignments will be removed, though organization members will remain in the organization.`
            : ""
        }
        confirmLabel="Delete team"
        variant="destructive"
        isPending={isDeletingTeam}
      />
    </div>
  );
}
