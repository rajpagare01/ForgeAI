package com.forgeai.identity.application.service;

import com.forgeai.identity.api.dto.OrganizationAssignmentContextResponse;
import com.forgeai.identity.api.dto.OrganizationAssignmentMembersResponse;
import com.forgeai.identity.application.port.out.OrganizationMembershipRepository;
import com.forgeai.identity.application.port.out.OrganizationRepository;
import com.forgeai.identity.application.port.out.RoleRepository;
import com.forgeai.identity.application.port.out.TeamMembershipRepository;
import com.forgeai.identity.application.port.out.TeamRepository;
import com.forgeai.identity.application.port.out.UserRepository;
import com.forgeai.identity.domain.exception.OrganizationAccessDeniedException;
import com.forgeai.identity.domain.model.*;
import com.forgeai.identity.domain.valueobject.Email;
import com.forgeai.identity.domain.valueobject.OrganizationSlug;
import com.forgeai.identity.domain.valueobject.Username;
import com.forgeai.identity.infrastructure.outbox.OutboxService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TaskAssignmentAuthorizationServiceTest {

    @Mock
    private OrganizationRepository organizationRepository;
    @Mock
    private OrganizationMembershipRepository membershipRepository;
    @Mock
    private RoleRepository roleRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private SecurityEventService securityEventService;
    @Mock
    private OutboxService outboxService;
    @Mock
    private TeamRepository teamRepository;
    @Mock
    private TeamMembershipRepository teamMembershipRepository;

    private OrganizationService organizationService;

    private UUID orgId;
    private UUID otherOrgId;
    private UUID teamAId;
    private UUID teamBId;

    private Role pmRole;
    private Role devRole;
    private Role testerRole;
    private Role viewerRole;
    private Role teamLeadRole;
    private Role customAssignRole;
    private Role otherOrgOwnerRole;

    @BeforeEach
    void setUp() {
        organizationService = new OrganizationService(
                organizationRepository,
                membershipRepository,
                roleRepository,
                userRepository,
                securityEventService,
                outboxService
        );
        organizationService.setTeamRepository(teamRepository);
        organizationService.setTeamMembershipRepository(teamMembershipRepository);

        orgId = UUID.randomUUID();
        otherOrgId = UUID.randomUUID();
        teamAId = UUID.randomUUID();
        teamBId = UUID.randomUUID();

        Organization activeOrg = new Organization();
        activeOrg.setId(orgId);
        activeOrg.setName("Forge Org");
        activeOrg.setSlug(new OrganizationSlug("forge-org"));
        activeOrg.setStatus(OrganizationStatus.ACTIVE);

        lenient().when(organizationRepository.findById(orgId)).thenReturn(Optional.of(activeOrg));

        Team teamA = new Team();
        teamA.setId(teamAId);
        teamA.setOrganizationId(orgId);
        teamA.setName("Platform Team");

        Team teamB = new Team();
        teamB.setId(teamBId);
        teamB.setOrganizationId(orgId);
        teamB.setName("Payments Team");

        lenient().when(teamRepository.findById(teamAId)).thenReturn(Optional.of(teamA));
        lenient().when(teamRepository.findById(teamBId)).thenReturn(Optional.of(teamB));

        pmRole = buildRole(UUID.randomUUID(), null, "PROJECT_MANAGER", RoleScope.ORGANIZATION, true,
                "PROJECT_READ", "PROJECT_CREATE", "PROJECT_UPDATE", "TASK_ASSIGN");
        devRole = buildRole(UUID.randomUUID(), null, "DEVELOPER", RoleScope.ORGANIZATION, true,
                "PROJECT_READ", "PROJECT_UPDATE");
        testerRole = buildRole(UUID.randomUUID(), null, "TESTER", RoleScope.ORGANIZATION, true,
                "PROJECT_READ", "PROJECT_UPDATE");
        viewerRole = buildRole(UUID.randomUUID(), null, "VIEWER", RoleScope.ORGANIZATION, true,
                "PROJECT_READ");
        teamLeadRole = buildRole(UUID.randomUUID(), null, "TEAM_LEAD", RoleScope.TEAM, true,
                "TEAM_UPDATE", "TEAM_MEMBER_ADD", "PROJECT_READ", "PROJECT_UPDATE", "TASK_ASSIGN");
        customAssignRole = buildRole(UUID.randomUUID(), orgId, "RELEASE_COORDINATOR", RoleScope.ORGANIZATION, false,
                "PROJECT_READ", "TASK_ASSIGN");
        otherOrgOwnerRole = buildRole(UUID.randomUUID(), otherOrgId, "CUSTOM_ADMIN", RoleScope.ORGANIZATION, false,
                "PROJECT_READ", "PROJECT_UPDATE", "TASK_ASSIGN");

        for (Role r : List.of(pmRole, devRole, testerRole, viewerRole, teamLeadRole, customAssignRole, otherOrgOwnerRole)) {
            lenient().when(roleRepository.findById(r.getId())).thenReturn(Optional.of(r));
        }
    }

    @Test
    @DisplayName("Baseline policy: PROJECT_MANAGER assigns DEVELOPER/TESTER while VIEWER and non-members are blocked")
    void enforcesBaselineRolesAndExcludesViewerFromEligibleMembers() {
        UUID pmId = UUID.randomUUID();
        UUID devId = UUID.randomUUID();
        UUID testerId = UUID.randomUUID();
        UUID viewerId = UUID.randomUUID();
        UUID suspendedId = UUID.randomUUID();
        UUID outsiderId = UUID.randomUUID();

        User pm = buildUser(pmId, "pmuser", "pm@forge.ai", "Pat", "Manager", UserStatus.ACTIVE);
        User dev = buildUser(devId, "devuser", "dev@forge.ai", "Dana", "Dev", UserStatus.ACTIVE);
        User tester = buildUser(testerId, "qauser", "qa@forge.ai", "Taylor", "QA", UserStatus.ACTIVE);
        User viewer = buildUser(viewerId, "vieweruser", "viewer@forge.ai", "Vic", "Viewer", UserStatus.ACTIVE);
        User suspended = buildUser(suspendedId, "suspuser", "susp@forge.ai", "Sam", "Suspended", UserStatus.SUSPENDED);
        User outsider = buildUser(outsiderId, "outsider", "out@forge.ai", "Owen", "Out", UserStatus.ACTIVE);

        OrganizationMembership pmMem = buildOrgMembership(pmId, orgId, pmRole.getId(), MembershipStatus.ACTIVE);
        OrganizationMembership devMem = buildOrgMembership(devId, orgId, devRole.getId(), MembershipStatus.ACTIVE);
        OrganizationMembership testerMem = buildOrgMembership(testerId, orgId, testerRole.getId(), MembershipStatus.ACTIVE);
        OrganizationMembership viewerMem = buildOrgMembership(viewerId, orgId, viewerRole.getId(), MembershipStatus.ACTIVE);
        OrganizationMembership suspMem = buildOrgMembership(suspendedId, orgId, devRole.getId(), MembershipStatus.ACTIVE);

        stubUserAndMembership(pm, orgId, pmMem);
        stubUserAndMembership(dev, orgId, devMem);
        stubUserAndMembership(tester, orgId, testerMem);
        stubUserAndMembership(viewer, orgId, viewerMem);
        stubUserAndMembership(suspended, orgId, suspMem);
        when(userRepository.findById(outsiderId)).thenReturn(Optional.of(outsider));
        when(membershipRepository.findByUserIdAndOrganizationId(outsiderId, orgId)).thenReturn(Optional.empty());

        when(membershipRepository.findByOrganizationId(orgId))
                .thenReturn(List.of(pmMem, devMem, testerMem, viewerMem, suspMem));
        when(userRepository.findAllById(anyList())).thenReturn(List.of(pm, dev, tester, viewer, suspended));

        OrganizationAssignmentContextResponse pmToDev = organizationService.getOrganizationAssignmentContext(orgId, pmId, devId, null);
        assertThat(pmToDev.actor().canAssignTasks()).isTrue();
        assertThat(pmToDev.assignee().canReceiveTasks()).isTrue();

        OrganizationAssignmentContextResponse devToTester = organizationService.getOrganizationAssignmentContext(orgId, devId, testerId, null);
        assertThat(devToTester.actor().canAssignTasks()).isFalse();
        assertThat(devToTester.actor().canCreateTasks()).isTrue();
        assertThat(devToTester.assignee().canReceiveTasks()).isTrue();

        OrganizationAssignmentContextResponse pmToViewer = organizationService.getOrganizationAssignmentContext(orgId, pmId, viewerId, null);
        assertThat(pmToViewer.assignee().activeOrgMember()).isTrue();
        assertThat(pmToViewer.assignee().canReceiveTasks()).isFalse();
        assertThat(pmToViewer.assignee().canAssignTasks()).isFalse();

        OrganizationAssignmentContextResponse pmToOutsider = organizationService.getOrganizationAssignmentContext(orgId, pmId, outsiderId, null);
        assertThat(pmToOutsider.assignee().activeOrgMember()).isFalse();
        assertThat(pmToOutsider.assignee().canReceiveTasks()).isFalse();

        OrganizationAssignmentMembersResponse members = organizationService.getOrganizationAssignmentMembers(orgId, pmId, null);
        assertThat(members.canAssign()).isTrue();
        assertThat(members.members())
                .extracting(m -> m.userId())
                .containsExactlyInAnyOrder(pmId, devId, testerId)
                .doesNotContain(viewerId, suspendedId, outsiderId);

        assertThatThrownBy(() -> organizationService.getOrganizationAssignmentMembers(orgId, outsiderId, null))
                .isInstanceOf(OrganizationAccessDeniedException.class);
    }

    @Test
    @DisplayName("TEAM_LEAD authority applies only within the project's defined team inside the same organization")
    void enforcesTeamLeadScopeStrictly() {
        UUID leadUserId = UUID.randomUUID();
        UUID devId = UUID.randomUUID();

        User lead = buildUser(leadUserId, "teamlead", "lead@forge.ai", "Lee", "Lead", UserStatus.ACTIVE);
        User dev = buildUser(devId, "dev2", "dev2@forge.ai", "Devon", "Two", UserStatus.ACTIVE);

        OrganizationMembership leadOrgMem = buildOrgMembership(leadUserId, orgId, devRole.getId(), MembershipStatus.ACTIVE);
        OrganizationMembership devOrgMem = buildOrgMembership(devId, orgId, devRole.getId(), MembershipStatus.ACTIVE);
        stubUserAndMembership(lead, orgId, leadOrgMem);
        stubUserAndMembership(dev, orgId, devOrgMem);

        TeamMembership leadOnTeamA = new TeamMembership();
        leadOnTeamA.setId(UUID.randomUUID());
        leadOnTeamA.setTeamId(teamAId);
        leadOnTeamA.setUserId(leadUserId);
        leadOnTeamA.setRoleId(teamLeadRole.getId());
        leadOnTeamA.setStatus(MembershipStatus.ACTIVE);

        lenient().when(teamMembershipRepository.findByTeamId(teamAId)).thenReturn(List.of(leadOnTeamA));
        lenient().when(teamMembershipRepository.findByTeamId(teamBId)).thenReturn(List.of());
        lenient().when(teamMembershipRepository.findByTeamIdAndUserId(teamAId, leadUserId)).thenReturn(Optional.of(leadOnTeamA));
        lenient().when(teamMembershipRepository.findByTeamIdAndUserId(teamBId, leadUserId)).thenReturn(Optional.empty());

        // Project without teamId: TEAM_LEAD grants no assignment permission
        OrganizationAssignmentContextResponse noTeam = organizationService.getOrganizationAssignmentContext(orgId, leadUserId, devId, null);
        assertThat(noTeam.teamScopeValid()).isTrue();
        assertThat(noTeam.actor().canAssignTasks()).isFalse();

        // Project in teamA: TEAM_LEAD grants assignment permission strictly within teamA;
        // teammates in teamA can receive tasks while non-team members cannot.
        OrganizationAssignmentContextResponse inTeamA = organizationService.getOrganizationAssignmentContext(orgId, leadUserId, devId, teamAId);
        assertThat(inTeamA.teamScopeValid()).isTrue();
        assertThat(inTeamA.actor().canAssignTasks()).isTrue();
        assertThat(inTeamA.actor().orgAssignAuthority()).isFalse();
        assertThat(inTeamA.actor().teamRoleName()).isEqualTo("TEAM_LEAD");
        assertThat(inTeamA.assignee().teamMember()).isFalse();
        assertThat(inTeamA.assignee().canReceiveTasks()).isTrue(); // Eligible at org level (e.g. for PM), but blocked for TEAM_LEAD because teamMember=false

        Role teamMemberRole = buildRole(UUID.randomUUID(), null, "TEAM_MEMBER", RoleScope.TEAM, true,
                "PROJECT_READ", "PROJECT_UPDATE");
        lenient().when(roleRepository.findById(teamMemberRole.getId())).thenReturn(Optional.of(teamMemberRole));
        UUID teamADevId = UUID.randomUUID();
        User teamADev = buildUser(teamADevId, "devA", "deva@forge.ai", "Aria", "TeamA", UserStatus.ACTIVE);
        OrganizationMembership teamADevOrgMem = buildOrgMembership(teamADevId, orgId, devRole.getId(), MembershipStatus.ACTIVE);
        stubUserAndMembership(teamADev, orgId, teamADevOrgMem);

        TeamMembership devOnTeamA = new TeamMembership();
        devOnTeamA.setId(UUID.randomUUID());
        devOnTeamA.setTeamId(teamAId);
        devOnTeamA.setUserId(teamADevId);
        devOnTeamA.setRoleId(teamMemberRole.getId());
        devOnTeamA.setStatus(MembershipStatus.ACTIVE);

        when(teamMembershipRepository.findByTeamId(teamAId)).thenReturn(List.of(leadOnTeamA, devOnTeamA));
        lenient().when(teamMembershipRepository.findByTeamIdAndUserId(teamAId, teamADevId)).thenReturn(Optional.of(devOnTeamA));
        when(membershipRepository.findByOrganizationId(orgId)).thenReturn(List.of(leadOrgMem, teamADevOrgMem, devOrgMem));
        when(userRepository.findAllById(anyList())).thenReturn(List.of(lead, teamADev, dev));

        OrganizationAssignmentContextResponse inTeamATeammate = organizationService.getOrganizationAssignmentContext(orgId, leadUserId, teamADevId, teamAId);
        assertThat(inTeamATeammate.actor().canAssignTasks()).isTrue();
        assertThat(inTeamATeammate.assignee().teamMember()).isTrue();
        assertThat(inTeamATeammate.assignee().canReceiveTasks()).isTrue();

        OrganizationAssignmentMembersResponse teamScopedMembers = organizationService.getOrganizationAssignmentMembers(orgId, leadUserId, teamAId);
        assertThat(teamScopedMembers.canAssign()).isTrue();
        assertThat(teamScopedMembers.members())
                .extracting(m -> m.userId())
                .containsExactlyInAnyOrder(leadUserId, teamADevId)
                .doesNotContain(devId);

        // Project in teamB: TEAM_LEAD of teamA grants no permission
        OrganizationAssignmentContextResponse inTeamB = organizationService.getOrganizationAssignmentContext(orgId, leadUserId, devId, teamBId);
        assertThat(inTeamB.teamScopeValid()).isTrue();
        assertThat(inTeamB.actor().canAssignTasks()).isFalse();

        // Foreign team belonging to another organization: invalid team scope fails closed
        UUID foreignTeamId = UUID.randomUUID();
        Team foreignTeam = new Team();
        foreignTeam.setId(foreignTeamId);
        foreignTeam.setOrganizationId(otherOrgId);
        when(teamRepository.findById(foreignTeamId)).thenReturn(Optional.of(foreignTeam));

        OrganizationAssignmentContextResponse foreignTeamCtx = organizationService.getOrganizationAssignmentContext(orgId, leadUserId, devId, foreignTeamId);
        assertThat(foreignTeamCtx.teamScopeValid()).isFalse();
        assertThat(foreignTeamCtx.actor().canAssignTasks()).isFalse();
    }

    @Test
    @DisplayName("Custom organization roles derive permissions from DB and permissions from another org grant no authority")
    void customRolesAndCrossOrgIsolation() {
        UUID customActorId = UUID.randomUUID();
        UUID foreignAdminId = UUID.randomUUID();
        UUID devId = UUID.randomUUID();

        User customActor = buildUser(customActorId, "relcoord", "rc@forge.ai", "Riley", "Coordinator", UserStatus.ACTIVE);
        User foreignAdmin = buildUser(foreignAdminId, "foreign", "foreign@other.ai", "Frank", "Other", UserStatus.ACTIVE);
        User dev = buildUser(devId, "dev3", "dev3@forge.ai", "Daria", "Three", UserStatus.ACTIVE);

        OrganizationMembership customMem = buildOrgMembership(customActorId, orgId, customAssignRole.getId(), MembershipStatus.ACTIVE);
        OrganizationMembership devMem = buildOrgMembership(devId, orgId, devRole.getId(), MembershipStatus.ACTIVE);
        stubUserAndMembership(customActor, orgId, customMem);
        stubUserAndMembership(dev, orgId, devMem);

        when(userRepository.findById(foreignAdminId)).thenReturn(Optional.of(foreignAdmin));
        when(membershipRepository.findByUserIdAndOrganizationId(foreignAdminId, orgId)).thenReturn(Optional.empty());

        OrganizationAssignmentContextResponse customAllowed = organizationService.getOrganizationAssignmentContext(orgId, customActorId, devId, null);
        assertThat(customAllowed.actor().canAssignTasks()).isTrue();
        assertThat(customAllowed.actor().roleName()).isEqualTo("RELEASE_COORDINATOR");

        OrganizationAssignmentContextResponse crossOrgDenied = organizationService.getOrganizationAssignmentContext(orgId, foreignAdminId, devId, null);
        assertThat(crossOrgDenied.actor().activeOrgMember()).isFalse();
        assertThat(crossOrgDenied.actor().canAssignTasks()).isFalse();
        assertThat(crossOrgDenied.actor().canCreateTasks()).isFalse();
    }

    private void stubUserAndMembership(User user, UUID orgId, OrganizationMembership membership) {
        lenient().when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));
        lenient().when(membershipRepository.findByUserIdAndOrganizationId(user.getId(), orgId)).thenReturn(Optional.of(membership));
    }

    private User buildUser(UUID id, String username, String email, String first, String last, UserStatus status) {
        User u = new User();
        u.setId(id);
        u.setUsername(new Username(username));
        u.setEmail(new Email(email));
        u.setFirstName(first);
        u.setLastName(last);
        u.setStatus(status);
        return u;
    }

    private OrganizationMembership buildOrgMembership(UUID userId, UUID orgId, UUID roleId, MembershipStatus status) {
        OrganizationMembership m = new OrganizationMembership();
        m.setId(UUID.randomUUID());
        m.setUserId(userId);
        m.setOrganizationId(orgId);
        m.setRoleId(roleId);
        m.setStatus(status);
        return m;
    }

    private Role buildRole(UUID id, UUID orgId, String name, RoleScope scope, boolean system, String... permCodes) {
        Role role = new Role();
        role.setId(id);
        role.setOrganizationId(orgId);
        role.setName(name);
        role.setScope(scope);
        role.setSystemDefined(system);
        Set<Permission> perms = new java.util.LinkedHashSet<>();
        for (String code : permCodes) {
            Permission p = new Permission();
            p.setId(UUID.randomUUID());
            p.setCode(code);
            perms.add(p);
        }
        role.setPermissions(perms);
        return role;
    }
}
