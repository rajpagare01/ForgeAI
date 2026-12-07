package com.forgeai.project.infrastructure.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class TenantContextFilterTest {

    private static final String TEST_SECRET = "forgeai-test-internal-secret";
    private TenantContextFilter filter;

    @BeforeEach
    void setUp() {
        filter = new TenantContextFilter();
        ReflectionTestUtils.setField(filter, "enforceInternalMarker", true);
        filter.setInternalSecret(TEST_SECRET);
        TenantContext.clear();
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("Untrusted caller with missing, forged, or stale static 'attested' header has X-Workspace-Scope and all identity headers stripped")
    void untrustedCallerStripsWorkspaceScopeAndIdentityHeaders() throws ServletException, IOException {
        for (String badSecret : new String[]{null, "attested", "wrong-secret"}) {
            MockHttpServletRequest request = new MockHttpServletRequest();
            if (badSecret != null) {
                request.addHeader("X-ForgeAI-Internal", badSecret);
            }
            request.addHeader("X-Org-Id", UUID.randomUUID().toString());
            request.addHeader("X-User-Id", UUID.randomUUID().toString());
            request.addHeader("X-Workspace-Id", UUID.randomUUID().toString());
            request.addHeader("X-Workspace-Scope", "ORGANIZATION");
            request.addHeader("X-User-Roles", "ADMIN");
            request.addHeader("X-Permissions", "project:write");

            AtomicReference<String> seenScope = new AtomicReference<>();
            AtomicReference<String> seenOrg = new AtomicReference<>();
            AtomicReference<String> seenWs = new AtomicReference<>();
            AtomicReference<UUID> ctxOrg = new AtomicReference<>();

            FilterChain chain = (req, res) -> {
                HttpServletRequest httpReq = (HttpServletRequest) req;
                seenScope.set(httpReq.getHeader("X-Workspace-Scope"));
                seenOrg.set(httpReq.getHeader("X-Org-Id"));
                seenWs.set(httpReq.getHeader("X-Workspace-Id"));
                ctxOrg.set(TenantContext.getOrganizationId());
            };

            filter.doFilter(request, new MockHttpServletResponse(), chain);

            assertThat(seenScope.get()).isNull();
            assertThat(seenOrg.get()).isNull();
            assertThat(seenWs.get()).isNull();
            assertThat(ctxOrg.get()).isNull();
        }
    }

    @Test
    @DisplayName("Attested caller with exact shared secret populates TenantContext including workspace scope")
    void attestedCallerWithValidSecretPopulatesContext() throws ServletException, IOException {
        MockHttpServletRequest request = new MockHttpServletRequest();
        UUID orgId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID wsId = UUID.randomUUID();
        request.addHeader("X-ForgeAI-Internal", TEST_SECRET);
        request.addHeader("X-Org-Id", orgId.toString());
        request.addHeader("X-User-Id", userId.toString());
        request.addHeader("X-Workspace-Id", wsId.toString());
        request.addHeader("X-Workspace-Scope", "ORGANIZATION");

        AtomicReference<UUID> observedOrg = new AtomicReference<>();
        AtomicReference<String> observedScope = new AtomicReference<>();
        FilterChain chain = (req, res) -> {
            observedOrg.set(TenantContext.getOrganizationId());
            observedScope.set(TenantContext.getWorkspaceScope());
        };

        filter.doFilter(request, new MockHttpServletResponse(), chain);

        assertThat(observedOrg.get()).isEqualTo(orgId);
        assertThat(observedScope.get()).isEqualTo("ORGANIZATION");
    }
}
