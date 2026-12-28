package com.forgeai.identity.application.service;

import com.forgeai.identity.api.dto.MemberAssignmentContextDto;
import com.forgeai.identity.api.dto.OrganizationAssignmentContextResponse;
import com.forgeai.identity.api.dto.OrganizationAssignmentMembersResponse;
import com.forgeai.identity.api.dto.OrganizationMemberResponse;
import com.forgeai.identity.application.port.out.OrganizationMembershipRepository;
import com.forgeai.identity.application.port.out.OrganizationRepository;
import com.forgeai.identity.application.port.out.RoleRepository;
import com.forgeai.identity.application.port.out.TeamMembershipRepository;
import com.forgeai.identity.application.port.out.TeamRepository;
import com.forgeai.identity.application.port.out.UserRepository;
import com.forgeai.identity.domain.exception.*;
import com.forgeai.identity.domain.model.*;
import com.forgeai.identity.domain.valueobject.Email;
import com.forgeai.identity.domain.valueobject.OrganizationSlug;
import com.forgeai.identity.domain.event.MemberRoleChangedEvent;
import com.forgeai.identity.domain.event.OrganizationCreatedEvent;
import com.forgeai.identity.infrastructure.outbox.OutboxService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
public class OrganizationService {

    private static final Logger log = LoggerFactory.getLogger(OrganizationService.class);

    private final OrganizationRepository organizationRepository;
    private final OrganizationMembershipRepository membershipRepository;
    private final RoleRepository roleRepository;
    private final UserRepository userRepository;
    private final SecurityEventService securityEventService;
    private final OutboxService outboxService;
    private final AuditService auditService;
    private WorkspaceService workspaceService;
    @Autowired(required = false)
    private StringRedisTemplate redisTemplate;
    @Autowired(required = false)
    private TeamRepository teamRepository;
    @Autowired(required = false)
    private TeamMembershipRepository teamMembershipRepository;

    public void setWorkspaceService(WorkspaceService workspaceService) {
        this.workspaceService = workspaceService;
    }

    public void setRedisTemplate(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    public void setTeamRepository(TeamRepository teamRepository) {
        this.teamRepository = teamRepository;
    }

    public void setTeamMembershipRepository(TeamMembershipRepository teamMembershipRepository) {
        this.teamMembershipRepository = teamMembershipRepository;
    }

    public OrganizationService(OrganizationRepository organizationRepository,
                               OrganizationMembershipRepository membershipRepository,
                               RoleRepository roleRepository,
                               UserRepository userRepository,
                               SecurityEventService securityEventService,
                               OutboxService outboxService) {
        this(organizationRepository, membershipRepository, roleRepository, userRepository,
                securityEventService, outboxService, null, null, null);
    }

    public OrganizationService(OrganizationRepository organizationRepository,
                               OrganizationMembershipRepository membershipRepository,
                               RoleRepository roleRepository,
                               UserRepository userRepository,
                               SecurityEventService securityEventService,
                               OutboxService outboxService,
                               AuditService auditService) {
        this(organizationRepository, membershipRepository, roleRepository, userRepository,
                securityEventService, outboxService, auditService, null, null);
    }

    public OrganizationService(OrganizationRepository organizationRepository,
                               OrganizationMembershipRepository membershipRepository,
                               RoleRepository roleRepository,
                               UserRepository userRepository,
                               SecurityEventService securityEventService,
                               OutboxService outboxService,
                               AuditService auditService,
                               WorkspaceService workspaceService) {
        this(organizationRepository, membershipRepository, roleRepository, userRepository,
                securityEventService, outboxService, auditService, workspaceService, null);
    }

    @Autowired
    public OrganizationService(OrganizationRepository organizationRepository,
                               OrganizationMembershipRepository membershipRepository,
                               RoleRepository roleRepository,
                               UserRepository userRepository,
                               SecurityEventService securityEventService,
                               OutboxService outboxService,
                               @Autowired(required = false) AuditService auditService,
                               @Autowired(required = false) WorkspaceService workspaceService,
                               @Autowired(required = false) StringRedisTemplate redisTemplate) {
        this.organizationRepository = organizationRepository;
        this.membershipRepository = membershipRepository;
        this.roleRepository = roleRepository;
        this.userRepository = userRepository;
        this.securityEventService = securityEventService;
        this.outboxService = outboxService;
        this.auditService = auditService;
        this.workspaceService = workspaceService;
        this.redisTemplate = redisTemplate;
    }

    @Transactional
    public Organization createOrganization(String name, String slug, String description, UUID creatorId) {
        OrganizationSlug slugObj = new OrganizationSlug(slug);

        if (organizationRepository.findBySlug(slugObj).isPresent()) {
            throw new InvalidOwnershipOperationException("Organization slug already in use");
        }

        Organization org = new Organization();
        org.setName(name);
        org.setSlug(slugObj);
        org.setDescription(description);
        org.setStatus(OrganizationStatus.ACTIVE);
        org.setCreatedAt(Instant.now());
        org.setUpdatedAt(Instant.now());
        
        Organization savedOrg = organizationRepository.save(org);

        Role ownerRole = getSystemRole("OWNER");

        OrganizationMembership membership = new OrganizationMembership();
        membership.setUserId(creatorId);
        membership.setOrganizationId(savedOrg.getId());
        membership.setRoleId(ownerRole.getId());
        membership.setStatus(MembershipStatus.ACTIVE);
        membership.setCreatedAt(Instant.now());
        membership.setUpdatedAt(Instant.now());

        membershipRepository.save(membership);

        securityEventService.recordEvent(creatorId, savedOrg.getId(), "ORGANIZATION_CREATED", null, null, "{\"message\": \"Organization created\"}");

        if (auditService != null) {
            auditService.recordEvent(
                    savedOrg.getId(),
                    creatorId != null ? creatorId.toString() : null,
                    "organization.created",
                    "ORGANIZATION",
                    savedOrg.getId().toString(),
                    "CREATE",
                    "SUCCESS",
                    Map.of("slug", savedOrg.getSlug().value(), "name", savedOrg.getName())
            );
        }

        if (outboxService != null) {
            outboxService.publish(OrganizationCreatedEvent.builder()
                    .organizationId(savedOrg.getId())
                    .slug(savedOrg.getSlug().value())
                    .name(savedOrg.getName())
                    .build(), null);
        }

        if (workspaceService != null) {
            try {
                workspaceService.getOrCreateOrganizationWorkspace(savedOrg.getId(), creatorId, savedOrg.getName());
            } catch (Exception e) {
                log.warn("Organization workspace provisioning warning: {}", e.getMessage());
            }
        }

        return savedOrg;
    }

    @Transactional(readOnly = true)
    public List<Organization> getUserOrganizations(UUID currentUserId) {
        List<OrganizationMembership> memberships = membershipRepository.findByUserId(currentUserId).stream()
                .filter(m -> m.getStatus() == MembershipStatus.ACTIVE)
                .toList();
        if (memberships.isEmpty()) {
            return List.of();
        }
        List<UUID> orgIds = memberships.stream()
                .map(OrganizationMembership::getOrganizationId)
                .distinct()
                .toList();
        Map<UUID, Organization> orgsById = organizationRepository.findAllById(orgIds).stream()
                .filter(o -> o != null && o.getStatus() == OrganizationStatus.ACTIVE)
                .collect(Collectors.toMap(Organization::getId, o -> o, (a, b) -> a));
        return memberships.stream()
                .map(m -> orgsById.get(m.getOrganizationId()))
                .filter(java.util.Objects::nonNull)
                .toList();
    }

    @Transactional(readOnly = true)
    public Organization getOrganization(UUID organizationId, UUID currentUserId) {
        Organization org = findActiveOrganization(organizationId);
        verifyActiveMembership(currentUserId, organizationId);
        return org;
    }

    @Transactional
    public Organization updateOrganization(UUID organizationId, String name, String description, UUID currentUserId) {
        Organization org = findActiveOrganization(organizationId);
        verifyAuthority(currentUserId, organizationId, "OWNER");

        org.setName(name);
        if (description != null) {
            org.setDescription(description);
        }
        org.setUpdatedAt(Instant.now());
        
        Organization saved = organizationRepository.save(org);
        
        securityEventService.recordEvent(currentUserId, organizationId, "ORGANIZATION_UPDATED", null, null, "{\"message\": \"Organization updated\"}");
        return saved;
    }

    @Transactional
    public void deactivateOrganization(UUID organizationId, UUID currentUserId) {
        Organization org = findActiveOrganization(organizationId);
        verifyAuthority(currentUserId, organizationId, "OWNER");

        org.setStatus(OrganizationStatus.INACTIVE);
        org.setUpdatedAt(Instant.now());
        organizationRepository.save(org);

        membershipRepository.findByOrganizationId(organizationId)
                .forEach(m -> evictRoleCache(m.getUserId(), organizationId));

        securityEventService.recordEvent(currentUserId, organizationId, "ORGANIZATION_DEACTIVATED", null, null, "{\"message\": \"Organization deactivated\"}");
    }

    @Transactional(readOnly = true)
    public List<OrganizationMemberResponse> getOrganizationMembers(UUID organizationId, UUID currentUserId) {
        findActiveOrganization(organizationId);
        verifyActiveMembership(currentUserId, organizationId);

        List<OrganizationMembership> memberships = membershipRepository.findByOrganizationId(organizationId);
        List<UUID> userIds = memberships.stream().map(OrganizationMembership::getUserId).toList();
        
        Map<UUID, User> users = userRepository.findAllById(userIds).stream()
                .collect(Collectors.toMap(User::getId, u -> u));

        Map<UUID, Role> roles = roleRepository.findByOrganizationId(organizationId).stream()
                .collect(Collectors.toMap(Role::getId, r -> r));

        // Add all system roles in a single batched query (eliminates 8 serial per-role queries)
        for (Role r : roleRepository.findSystemRoles()) {
            roles.putIfAbsent(r.getId(), r);
        }

        return memberships.stream().map(m -> {
            User user = users.get(m.getUserId());
            Role role = roles.get(m.getRoleId());
            return new OrganizationMemberResponse(
                    m.getId(),
                    m.getUserId(),
                    user != null ? user.getUsername().value() : "Unknown",
                    user != null ? user.getEmail().value() : "Unknown",
                    role != null ? role.getName() : "Unknown",
                    m.getStatus().name()
            );
        }).toList();
    }

    @Transactional(readOnly = true)
    public OrganizationMemberResponse getMyOrganizationMembership(UUID organizationId, UUID currentUserId) {
        findActiveOrganization(organizationId);
        OrganizationMembership membership = verifyActiveMembership(currentUserId, organizationId);
        User user = userRepository.findById(currentUserId).orElse(null);
        Role role = membership.getRoleId() != null ? roleRepository.findById(membership.getRoleId()).orElse(null) : null;
        return new OrganizationMemberResponse(
                membership.getId(),
                membership.getUserId(),
                user != null ? user.getUsername().value() : "Unknown",
                user != null ? user.getEmail().value() : "Unknown",
                role != null ? role.getName() : "Unknown",
                membership.getStatus().name()
        );
    }

    @Transactional
    public OrganizationMembership addOrganizationMemberByIdentifier(
            UUID organizationId,
            UUID currentUserId,
            UUID targetUserId,
            String email,
            String roleName) {
        findActiveOrganization(organizationId);
        verifyAuthority(currentUserId, organizationId, "OWNER");

        UUID resolvedUserId = targetUserId;
        if (resolvedUserId == null) {
            if (email == null || email.isBlank()) {
                throw new IllegalArgumentException("Provide either a valid email address or User UUID.");
            }
            Email emailVo = new Email(email.trim().toLowerCase(java.util.Locale.ROOT));
            User targetUser = userRepository.findByEmail(emailVo)
                    .orElseThrow(() -> new IllegalArgumentException(
                            "No ForgeAI account found for that email. Use the Invitations tab to send them an invite."));
            resolvedUserId = targetUser.getId();
        }

        return addOrganizationMember(organizationId, currentUserId, resolvedUserId, roleName);
    }

    @Transactional
    public OrganizationMembership addOrganizationMember(UUID organizationId, UUID currentUserId, UUID targetUserId, String roleName) {
        findActiveOrganization(organizationId);
        verifyAuthority(currentUserId, organizationId, "OWNER");

        var existingOpt = membershipRepository.findByUserIdAndOrganizationId(targetUserId, organizationId);
        if (existingOpt.isPresent() && existingOpt.get().getStatus() == MembershipStatus.ACTIVE) {
            throw new DuplicateMembershipException("User is already a member of this organization");
        }

        userRepository.findById(targetUserId).orElseThrow(() -> new UserNotFoundException("Target user not found"));

        Role targetRole = getSystemRole(roleName);
        if (targetRole.getScope() != RoleScope.ORGANIZATION) {
            throw new InvalidMembershipRoleException("Role must be organization-scoped");
        }
        if (roleName.equals("OWNER")) {
            throw new InvalidMembershipRoleException("Cannot directly assign OWNER role. Use ownership transfer.");
        }

        OrganizationMembership membership;
        if (existingOpt.isPresent()) {
            membership = existingOpt.get();
            membership.setRoleId(targetRole.getId());
            membership.setStatus(MembershipStatus.ACTIVE);
            membership.setUpdatedAt(Instant.now());
        } else {
            membership = new OrganizationMembership();
            membership.setUserId(targetUserId);
            membership.setOrganizationId(organizationId);
            membership.setRoleId(targetRole.getId());
            membership.setStatus(MembershipStatus.ACTIVE);
            membership.setCreatedAt(Instant.now());
            membership.setUpdatedAt(Instant.now());
        }

        OrganizationMembership saved = membershipRepository.save(membership);

        evictRoleCache(targetUserId, organizationId);
        securityEventService.recordEvent(currentUserId, organizationId, "ORGANIZATION_MEMBER_ADDED", null, null, "{\"targetUserId\": \"" + targetUserId + "\"}");
        return saved;
    }

    @Transactional
    public void removeOrganizationMember(UUID organizationId, UUID currentUserId, UUID targetUserId) {
        organizationRepository.findByIdForUpdate(organizationId).orElseThrow(() -> new OrganizationNotFoundException("Organization not found"));
        findActiveOrganization(organizationId);
        verifyAuthority(currentUserId, organizationId, "OWNER");

        OrganizationMembership membership = membershipRepository.findByUserIdAndOrganizationId(targetUserId, organizationId)
                .orElseThrow(() -> new MembershipNotFoundException("Membership not found"));

        Role ownerRole = getSystemRole("OWNER");
        if (membership.getRoleId().equals(ownerRole.getId()) && membership.getStatus() == MembershipStatus.ACTIVE) {
            long activeOwnerCount = getActiveOwnerCount(organizationId, ownerRole.getId());
            if (activeOwnerCount <= 1) {
                throw new InvalidOwnershipOperationException("Cannot remove the last active owner of the organization");
            }
        }

        membership.setStatus(MembershipStatus.INACTIVE);
        membership.setUpdatedAt(Instant.now());
        membershipRepository.save(membership);

        evictRoleCache(targetUserId, organizationId);
        securityEventService.recordEvent(currentUserId, organizationId, "ORGANIZATION_MEMBER_REMOVED", null, null, "{\"targetUserId\": \"" + targetUserId + "\"}");
    }

    @Transactional
    public OrganizationMembership changeOrganizationMemberRole(UUID organizationId, UUID currentUserId, UUID targetUserId, String newRoleName) {
        organizationRepository.findByIdForUpdate(organizationId).orElseThrow(() -> new OrganizationNotFoundException("Organization not found"));
        findActiveOrganization(organizationId);
        verifyAuthority(currentUserId, organizationId, "OWNER");

        OrganizationMembership membership = membershipRepository.findByUserIdAndOrganizationId(targetUserId, organizationId)
                .orElseThrow(() -> new MembershipNotFoundException("Membership not found"));

        Role newRole = getSystemRole(newRoleName);
        if (newRole.getScope() != RoleScope.ORGANIZATION) {
            throw new InvalidMembershipRoleException("Role must be organization-scoped");
        }

        Role ownerRole = getSystemRole("OWNER");
        if (membership.getRoleId().equals(ownerRole.getId()) && !newRole.getId().equals(ownerRole.getId()) && membership.getStatus() == MembershipStatus.ACTIVE) {
            long activeOwnerCount = getActiveOwnerCount(organizationId, ownerRole.getId());
            if (activeOwnerCount <= 1) {
                throw new InvalidOwnershipOperationException("Cannot downgrade the last active owner of the organization");
            }
        }

        membership.setRoleId(newRole.getId());
        membership.setUpdatedAt(Instant.now());
        OrganizationMembership saved = membershipRepository.save(membership);

        evictRoleCache(targetUserId, organizationId);
        securityEventService.recordEvent(currentUserId, organizationId, "ORGANIZATION_MEMBER_ROLE_CHANGED", null, null, "{\"targetUserId\": \"" + targetUserId + "\", \"newRole\": \"" + newRoleName + "\"}");

        if (auditService != null) {
            auditService.recordEvent(
                    organizationId,
                    currentUserId != null ? currentUserId.toString() : null,
                    "organization.member_role_changed",
                    "MEMBERSHIP",
                    targetUserId.toString(),
                    "UPDATE_ROLE",
                    "SUCCESS",
                    Map.of("targetUserId", targetUserId.toString(), "newRole", newRoleName)
            );
        }

        if (outboxService != null) {
            outboxService.publish(MemberRoleChangedEvent.builder()
                    .organizationId(organizationId)
                    .userId(targetUserId)
                    .roleName(newRoleName)
                    .status(saved.getStatus() != null ? saved.getStatus().name() : null)
                    .build(), null);
        }

        return saved;
    }

    @Transactional
    public void transferOrganizationOwnership(UUID organizationId, UUID currentOwnerId, UUID newOwnerId) {
        organizationRepository.findByIdForUpdate(organizationId).orElseThrow(() -> new OrganizationNotFoundException("Organization not found"));
        findActiveOrganization(organizationId);
        
        OrganizationMembership currentOwnerMembership = membershipRepository.findByUserIdAndOrganizationId(currentOwnerId, organizationId)
                .orElseThrow(() -> new MembershipNotFoundException("Current owner membership not found"));
        if (currentOwnerMembership.getStatus() != MembershipStatus.ACTIVE) {
            throw new OrganizationAccessDeniedException("Current user is not active in this organization");
        }

        Role ownerRole = getSystemRole("OWNER");
        if (!currentOwnerMembership.getRoleId().equals(ownerRole.getId())) {
            throw new InvalidOwnershipOperationException("Current user is not an owner");
        }

        OrganizationMembership newOwnerMembership = membershipRepository.findByUserIdAndOrganizationId(newOwnerId, organizationId)
                .orElseThrow(() -> new MembershipNotFoundException("New owner membership not found"));
        if (newOwnerMembership.getStatus() != MembershipStatus.ACTIVE) {
            throw new InvalidOwnershipOperationException("New owner is not an active member");
        }

        newOwnerMembership.setRoleId(ownerRole.getId());
        newOwnerMembership.setUpdatedAt(Instant.now());
        membershipRepository.save(newOwnerMembership);

        Role adminRole = getSystemRole("ADMIN");
        currentOwnerMembership.setRoleId(adminRole.getId());
        currentOwnerMembership.setUpdatedAt(Instant.now());
        membershipRepository.save(currentOwnerMembership);

        evictRoleCache(currentOwnerId, organizationId);
        evictRoleCache(newOwnerId, organizationId);
        securityEventService.recordEvent(currentOwnerId, organizationId, "ORGANIZATION_OWNERSHIP_TRANSFERRED", null, null, "{\"newOwnerUserId\": \"" + newOwnerId + "\"}");
    }

    @Transactional
    public void leaveOrganization(UUID organizationId, UUID currentUserId) {
        organizationRepository.findByIdForUpdate(organizationId).orElseThrow(() -> new OrganizationNotFoundException("Organization not found"));
        findActiveOrganization(organizationId);

        OrganizationMembership membership = membershipRepository.findByUserIdAndOrganizationId(currentUserId, organizationId)
                .orElseThrow(() -> new MembershipNotFoundException("Membership not found"));

        Role ownerRole = getSystemRole("OWNER");
        if (membership.getRoleId().equals(ownerRole.getId()) && membership.getStatus() == MembershipStatus.ACTIVE) {
            long activeOwnerCount = getActiveOwnerCount(organizationId, ownerRole.getId());
            if (activeOwnerCount <= 1) {
                throw new InvalidOwnershipOperationException("Cannot leave as the last active owner of the organization");
            }
        }

        membership.setStatus(MembershipStatus.INACTIVE);
        membership.setUpdatedAt(Instant.now());
        membershipRepository.save(membership);

        evictRoleCache(currentUserId, organizationId);
        securityEventService.recordEvent(currentUserId, organizationId, "ORGANIZATION_MEMBER_LEFT", null, null, "{}");
    }

    private void evictRoleCache(UUID userId, UUID orgId) {
        if (redisTemplate != null && userId != null && orgId != null) {
            try {
                redisTemplate.delete("user:role:" + userId + ":" + orgId);
            } catch (Exception e) {
                log.warn("Failed to evict Redis role cache for user={} org={}: {}", userId, orgId, e.getMessage());
            }
        }
    }

    private Organization findActiveOrganization(UUID organizationId) {
        Organization org = organizationRepository.findById(organizationId)
                .orElseThrow(() -> new OrganizationNotFoundException("Organization not found"));
        if (org.getStatus() != OrganizationStatus.ACTIVE) {
            throw new OrganizationNotFoundException("Organization is not active");
        }
        return org;
    }

    private OrganizationMembership verifyActiveMembership(UUID userId, UUID organizationId) {
        OrganizationMembership membership = membershipRepository.findByUserIdAndOrganizationId(userId, organizationId)
                .orElseThrow(() -> new OrganizationAccessDeniedException("User is not a member of this organization"));
        if (membership.getStatus() != MembershipStatus.ACTIVE) {
            throw new OrganizationAccessDeniedException("Membership is not active");
        }
        return membership;
    }

    private void verifyAuthority(UUID userId, UUID organizationId, String requiredRoleName) {
        OrganizationMembership membership = verifyActiveMembership(userId, organizationId);
        Role role = roleRepository.findById(membership.getRoleId())
                .orElseThrow(() -> new RoleNotFoundException("Role not found"));
        if (!role.getName().equals(requiredRoleName)) {
            throw new OrganizationAccessDeniedException("Insufficient organization permissions");
        }
    }

    private Role getSystemRole(String roleName) {
        return roleRepository.findSystemRoleByName(roleName)
                .orElseThrow(() -> new RoleNotFoundException("System role " + roleName + " not found"));
    }

    /**
     * Evaluates live organization and optional team assignment permissions for an acting user
     * and optional candidate assignee. Enforces the baseline policy:
     * - OWNER, ADMIN, PROJECT_MANAGER, or custom org roles with TASK_ASSIGN may assign tasks.
     * - TEAM_LEAD authority applies only when teamId matches a valid team in this organization
     *   and the actor holds an active TEAM_LEAD / TASK_ASSIGN membership in that team.
     * - VIEWER is strictly read-only and may neither assign nor receive tasks.
     * - Permissions or memberships from other organizations grant no authority.
     */
    @Transactional(readOnly = true)
    public OrganizationAssignmentContextResponse getOrganizationAssignmentContext(
            UUID organizationId,
            UUID actorUserId,
            UUID assigneeUserId,
            UUID teamId) {
        findActiveOrganization(organizationId);
        boolean validTeamScope = isValidTeamScope(organizationId, teamId);

        Map<UUID, Role> roleCache = new HashMap<>();
        Map<UUID, TeamMembership> teamMembershipsByUser = loadActiveTeamMemberships(teamId, validTeamScope);

        MemberAssignmentContextDto actor = actorUserId != null
                ? evaluateMemberAssignmentContext(organizationId, teamId, validTeamScope, actorUserId, roleCache, teamMembershipsByUser)
                : null;
        MemberAssignmentContextDto assignee = assigneeUserId != null
                ? evaluateMemberAssignmentContext(organizationId, teamId, validTeamScope, assigneeUserId, roleCache, teamMembershipsByUser)
                : null;

        return new OrganizationAssignmentContextResponse(organizationId, teamId, validTeamScope, actor, assignee);
    }

    /**
     * Lists active organization members eligible to receive tasks within the specified project scope,
     * along with the acting user's task creation/assignment authority.
     */
    @Transactional(readOnly = true)
    public OrganizationAssignmentMembersResponse getOrganizationAssignmentMembers(
            UUID organizationId,
            UUID actorUserId,
            UUID teamId) {
        findActiveOrganization(organizationId);
        if (actorUserId == null) {
            throw new OrganizationAccessDeniedException("Authenticated user is required");
        }
        boolean validTeamScope = isValidTeamScope(organizationId, teamId);

        Map<UUID, Role> roleCache = new HashMap<>();
        Map<UUID, TeamMembership> teamMembershipsByUser = loadActiveTeamMemberships(teamId, validTeamScope);

        MemberAssignmentContextDto actor = evaluateMemberAssignmentContext(
                organizationId, teamId, validTeamScope, actorUserId, roleCache, teamMembershipsByUser);
        if (!actor.activeOrgMember()) {
            throw new OrganizationAccessDeniedException("User is not an active member of this organization");
        }
        if (!validTeamScope) {
            throw new OrganizationAccessDeniedException("Project team does not belong to this organization");
        }

        List<OrganizationMembership> activeMemberships = membershipRepository.findByOrganizationId(organizationId).stream()
                .filter(m -> m.getStatus() == MembershipStatus.ACTIVE && m.getUserId() != null)
                .toList();

        List<UUID> userIds = activeMemberships.stream()
                .map(OrganizationMembership::getUserId)
                .distinct()
                .toList();
        Map<UUID, User> usersById = userIds.isEmpty()
                ? Map.of()
                : userRepository.findAllById(userIds).stream()
                        .collect(Collectors.toMap(User::getId, u -> u, (a, b) -> a));

        final boolean teamRestrictedActor = actor.canAssignTasks() && !Boolean.TRUE.equals(actor.orgAssignAuthority());
        List<MemberAssignmentContextDto> eligibleMembers = activeMemberships.stream()
                .map(membership -> evaluateMembershipContext(
                        organizationId,
                        teamId,
                        validTeamScope,
                        membership.getUserId(),
                        usersById.get(membership.getUserId()),
                        membership,
                        roleCache,
                        teamMembershipsByUser))
                .filter(MemberAssignmentContextDto::canReceiveTasks)
                .filter(m -> !teamRestrictedActor || m.teamMember())
                .sorted(Comparator
                        .comparing((MemberAssignmentContextDto m) -> m.displayName() != null ? m.displayName().toLowerCase() : "")
                        .thenComparing(m -> m.email() != null ? m.email().toLowerCase() : "")
                        .thenComparing(m -> m.userId().toString()))
                .toList();

        return new OrganizationAssignmentMembersResponse(
                organizationId,
                teamId,
                validTeamScope,
                actor.canAssignTasks(),
                actor.canCreateTasks(),
                eligibleMembers
        );
    }

    /**
     * Looks up basic user identity and active status for personal workspace assignment checks.
     */
    @Transactional(readOnly = true)
    public MemberAssignmentContextDto getUserAssignmentProfile(UUID userId) {
        if (userId == null) {
            return new MemberAssignmentContextDto(
                    null, null, null, null, null, null, "MISSING",
                    false, null, null, null, false, Set.of(), false, false, false
            );
        }
        User user = userRepository.findById(userId).orElse(null);
        if (user == null) {
            return new MemberAssignmentContextDto(
                    userId, null, null, null, null, userId.toString(), "MISSING",
                    false, null, null, null, false, Set.of(), false, false, false
            );
        }
        boolean activeUser = user.getStatus() == UserStatus.ACTIVE;
        String username = user.getUsername() != null ? user.getUsername().value() : null;
        String email = user.getEmail() != null ? user.getEmail().value() : null;
        return new MemberAssignmentContextDto(
                user.getId(),
                username,
                email,
                user.getFirstName(),
                user.getLastName(),
                resolveDisplayName(user),
                user.getStatus() != null ? user.getStatus().name() : "UNKNOWN",
                false,
                null,
                "OWNER",
                null,
                false,
                Set.of(),
                activeUser,
                activeUser,
                activeUser
        );
    }

    private boolean isValidTeamScope(UUID organizationId, UUID teamId) {
        if (teamId == null) {
            return true;
        }
        if (teamRepository == null) {
            return false;
        }
        return teamRepository.findById(teamId)
                .map(team -> organizationId.equals(team.getOrganizationId()))
                .orElse(false);
    }

    private Map<UUID, TeamMembership> loadActiveTeamMemberships(UUID teamId, boolean validTeamScope) {
        if (teamId == null || !validTeamScope || teamMembershipRepository == null) {
            return Map.of();
        }
        return teamMembershipRepository.findByTeamId(teamId).stream()
                .filter(tm -> tm.getStatus() == MembershipStatus.ACTIVE && tm.getUserId() != null)
                .collect(Collectors.toMap(TeamMembership::getUserId, tm -> tm, (a, b) -> a));
    }

    private MemberAssignmentContextDto evaluateMemberAssignmentContext(
            UUID organizationId,
            UUID teamId,
            boolean validTeamScope,
            UUID userId,
            Map<UUID, Role> roleCache,
            Map<UUID, TeamMembership> teamMembershipsByUser) {
        User user = userRepository.findById(userId).orElse(null);
        OrganizationMembership membership = membershipRepository.findByUserIdAndOrganizationId(userId, organizationId)
                .orElse(null);
        return evaluateMembershipContext(
                organizationId, teamId, validTeamScope, userId, user, membership, roleCache, teamMembershipsByUser);
    }

    private MemberAssignmentContextDto evaluateMembershipContext(
            UUID organizationId,
            UUID teamId,
            boolean validTeamScope,
            UUID userId,
            User user,
            OrganizationMembership membership,
            Map<UUID, Role> roleCache,
            Map<UUID, TeamMembership> teamMembershipsByUser) {
        if (user == null) {
            return new MemberAssignmentContextDto(
                    userId, null, null, null, null, userId != null ? userId.toString() : null,
                    "MISSING", false,
                    membership != null && membership.getStatus() != null ? membership.getStatus().name() : null,
                    null, null, false, Set.of(), false, false, false
            );
        }

        boolean userActive = user.getStatus() == UserStatus.ACTIVE;
        boolean orgMemberActive = membership != null
                && organizationId.equals(membership.getOrganizationId())
                && membership.getStatus() == MembershipStatus.ACTIVE;
        boolean activeOrgMember = userActive && orgMemberActive;

        Role orgRole = (membership != null && membership.getRoleId() != null)
                ? resolveRoleCached(membership.getRoleId(), roleCache)
                : null;
        boolean validOrgRole = orgRole != null
                && (orgRole.getOrganizationId() == null || organizationId.equals(orgRole.getOrganizationId()))
                && orgRole.getScope() != RoleScope.TEAM;
        String orgRoleName = validOrgRole ? orgRole.getName() : null;

        Set<String> orgPermissions = new LinkedHashSet<>();
        if (activeOrgMember && validOrgRole && orgRole.getPermissions() != null) {
            orgRole.getPermissions().stream()
                    .map(Permission::getCode)
                    .filter(Objects::nonNull)
                    .forEach(orgPermissions::add);
        }
        Set<String> effectivePermissions = new LinkedHashSet<>(orgPermissions);

        boolean teamMember = false;
        String teamRoleName = null;
        if (teamId != null && validTeamScope && activeOrgMember) {
            TeamMembership teamMembership = teamMembershipsByUser.get(userId);
            if (teamMembership == null && teamMembershipRepository != null) {
                teamMembership = teamMembershipRepository.findByTeamIdAndUserId(teamId, userId)
                        .filter(tm -> tm.getStatus() == MembershipStatus.ACTIVE)
                        .orElse(null);
            }
            if (teamMembership != null && teamMembership.getStatus() == MembershipStatus.ACTIVE) {
                teamMember = true;
                Role teamRole = teamMembership.getRoleId() != null
                        ? resolveRoleCached(teamMembership.getRoleId(), roleCache)
                        : null;
                boolean validTeamRole = teamRole != null
                        && (teamRole.getOrganizationId() == null || organizationId.equals(teamRole.getOrganizationId()))
                        && teamRole.getScope() == RoleScope.TEAM;
                if (validTeamRole) {
                    teamRoleName = teamRole.getName();
                    if (teamRole.getPermissions() != null) {
                        teamRole.getPermissions().stream()
                                .map(Permission::getCode)
                                .filter(Objects::nonNull)
                                .forEach(effectivePermissions::add);
                    }
                }
            }
        }

        boolean isViewer = "VIEWER".equalsIgnoreCase(orgRoleName) || "VIEWER".equalsIgnoreCase(teamRoleName);
        boolean orgAssignAuthority = activeOrgMember
                && validTeamScope
                && !isViewer
                && orgPermissions.contains(PermissionCode.TASK_ASSIGN.name());
        boolean canAssignTasks = activeOrgMember
                && validTeamScope
                && !isViewer
                && effectivePermissions.contains(PermissionCode.TASK_ASSIGN.name());
        boolean canCreateTasks = activeOrgMember
                && validTeamScope
                && !isViewer
                && (effectivePermissions.contains(PermissionCode.PROJECT_UPDATE.name())
                    || effectivePermissions.contains(PermissionCode.TASK_ASSIGN.name()));
        boolean canReceiveTasks = activeOrgMember
                && validTeamScope
                && !isViewer
                && (effectivePermissions.contains(PermissionCode.PROJECT_UPDATE.name())
                    || effectivePermissions.contains(PermissionCode.TASK_ASSIGN.name()));

        return new MemberAssignmentContextDto(
                user.getId(),
                user.getUsername() != null ? user.getUsername().value() : null,
                user.getEmail() != null ? user.getEmail().value() : null,
                user.getFirstName(),
                user.getLastName(),
                resolveDisplayName(user),
                user.getStatus() != null ? user.getStatus().name() : "UNKNOWN",
                activeOrgMember,
                membership != null && membership.getStatus() != null ? membership.getStatus().name() : null,
                orgRoleName,
                teamRoleName,
                teamMember,
                Set.copyOf(effectivePermissions),
                canAssignTasks,
                canCreateTasks,
                canReceiveTasks,
                orgAssignAuthority
        );
    }

    private Role resolveRoleCached(UUID roleId, Map<UUID, Role> roleCache) {
        if (roleCache.containsKey(roleId)) {
            return roleCache.get(roleId);
        }
        Role loaded = roleRepository.findById(roleId).orElse(null);
        roleCache.put(roleId, loaded);
        return loaded;
    }

    private String resolveDisplayName(User user) {
        String fullName = Stream.of(user.getFirstName(), user.getLastName())
                .filter(s -> s != null && !s.isBlank())
                .collect(Collectors.joining(" "));
        if (!fullName.isBlank()) {
            return fullName;
        }
        if (user.getUsername() != null && user.getUsername().value() != null && !user.getUsername().value().isBlank()) {
            return user.getUsername().value();
        }
        if (user.getEmail() != null && user.getEmail().value() != null && !user.getEmail().value().isBlank()) {
            return user.getEmail().value();
        }
        return user.getId() != null ? user.getId().toString() : "Unknown User";
    }

    private long getActiveOwnerCount(UUID organizationId, UUID ownerRoleId) {
        return membershipRepository.findByOrganizationId(organizationId).stream()
                .filter(m -> m.getRoleId().equals(ownerRoleId) && m.getStatus() == MembershipStatus.ACTIVE)
                .count();
    }
}
