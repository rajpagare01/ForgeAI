package com.forgeai.sourcecontrol.infrastructure.security;

import jakarta.annotation.PostConstruct;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

@Slf4j
@Component
public class TenantContextFilter extends OncePerRequestFilter {

    public static final String HEADER_INTERNAL_ATTESTATION = "X-ForgeAI-Internal";

    @Value("${forgeai.security.enforce-internal-marker:true}")
    private boolean enforceInternalMarker;

    @Value("${forgeai.security.internal-secret:}")
    private String internalSecret = "";

    @Autowired(required = false)
    private Environment environment;

    @PostConstruct
    void validateInternalSecret() {
        if (environment != null
                && environment.acceptsProfiles(Profiles.of("prod", "production"))
                && (internalSecret == null || internalSecret.isBlank())) {
            throw new IllegalStateException("FORGEAI_INTERNAL_SECRET (forgeai.security.internal-secret) must be set in production");
        }
    }

    public void setInternalSecret(String internalSecret) {
        this.internalSecret = internalSecret != null ? internalSecret.trim() : "";
    }

    public static boolean isValidInternalSecret(String expected, String provided) {
        if (expected == null || expected.isBlank() || provided == null || provided.isBlank()) {
            return false;
        }
        return MessageDigest.isEqual(
                expected.trim().getBytes(StandardCharsets.UTF_8),
                provided.trim().getBytes(StandardCharsets.UTF_8)
        );
    }

    public static final String HEADER_ORG_ID = "X-Org-Id";
    public static final String HEADER_USER_ID = "X-User-Id";
    public static final String HEADER_PERMISSIONS = "X-Permissions";

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        try {
            String attestation = request.getHeader(HEADER_INTERNAL_ATTESTATION);
            boolean isAttested = isValidInternalSecret(internalSecret, attestation);

            HttpServletRequest effectiveRequest = request;

            if (!enforceInternalMarker || isAttested) {
                String orgIdHeader = request.getHeader(HEADER_ORG_ID);
                if (orgIdHeader == null || orgIdHeader.isBlank()) {
                    orgIdHeader = request.getHeader("X-Organization-Id");
                }
                if (orgIdHeader != null && !orgIdHeader.isBlank()) {
                    try {
                        TenantContext.setOrganizationId(UUID.fromString(orgIdHeader.trim()));
                    } catch (IllegalArgumentException e) {
                        log.warn("Invalid UUID format in org header: {}", orgIdHeader);
                    }
                }

                String wsIdHeader = request.getHeader("X-Workspace-Id");
                if (wsIdHeader != null && !wsIdHeader.isBlank()) {
                    try {
                        TenantContext.setWorkspaceId(UUID.fromString(wsIdHeader.trim()));
                    } catch (IllegalArgumentException e) {
                        log.warn("Invalid UUID format in X-Workspace-Id: {}", wsIdHeader);
                    }
                }

                String wsScopeHeader = request.getHeader("X-Workspace-Scope");
                if (wsScopeHeader != null && !wsScopeHeader.isBlank()) {
                    TenantContext.setWorkspaceScope(wsScopeHeader.trim().toUpperCase());
                } else if (TenantContext.getOrganizationId() != null) {
                    TenantContext.setWorkspaceScope("ORGANIZATION");
                } else if (TenantContext.getWorkspaceId() != null) {
                    TenantContext.setWorkspaceScope("PERSONAL");
                }

                String userIdHeader = request.getHeader(HEADER_USER_ID);
                if (userIdHeader != null && !userIdHeader.isBlank()) {
                    try {
                        TenantContext.setUserId(UUID.fromString(userIdHeader.trim()));
                    } catch (IllegalArgumentException e) {
                        log.warn("Invalid UUID format in {}: {}", HEADER_USER_ID, userIdHeader);
                    }
                }

                String permissionsHeader = request.getHeader(HEADER_PERMISSIONS);
                if (permissionsHeader != null && !permissionsHeader.isBlank()) {
                    List<String> permissions = Arrays.stream(permissionsHeader.split(","))
                            .map(String::trim)
                            .filter(s -> !s.isEmpty())
                            .toList();
                    TenantContext.setPermissions(permissions);
                } else {
                    TenantContext.setPermissions(Collections.emptyList());
                }
            } else {
                // Untrusted caller without internal gateway attestation: strip identity headers from downstream inspection
                effectiveRequest = new HttpServletRequestWrapper(request) {
                    @Override
                    public String getHeader(String name) {
                        if (isIdentityHeader(name)) return null;
                        return super.getHeader(name);
                    }

                    @Override
                    public Enumeration<String> getHeaders(String name) {
                        if (isIdentityHeader(name)) return Collections.emptyEnumeration();
                        return super.getHeaders(name);
                    }

                    private boolean isIdentityHeader(String name) {
                        return "X-User-Id".equalsIgnoreCase(name) ||
                               "X-Org-Id".equalsIgnoreCase(name) ||
                               "X-Organization-Id".equalsIgnoreCase(name) ||
                               "X-Workspace-Id".equalsIgnoreCase(name) ||
                               "X-Workspace-Scope".equalsIgnoreCase(name) ||
                               "X-User-Roles".equalsIgnoreCase(name) ||
                               "X-Permissions".equalsIgnoreCase(name);
                    }
                };
            }

            filterChain.doFilter(effectiveRequest, response);
        } finally {
            TenantContext.clear();
        }
    }
}
