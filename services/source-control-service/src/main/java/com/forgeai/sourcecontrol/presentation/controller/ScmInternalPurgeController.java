package com.forgeai.sourcecontrol.presentation.controller;

import com.forgeai.sourcecontrol.application.service.ScmTenantPurgeService;
import com.forgeai.sourcecontrol.infrastructure.security.TenantContext;
import com.forgeai.sourcecontrol.infrastructure.security.TenantContextFilter;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/internal")
@RequiredArgsConstructor
public class ScmInternalPurgeController {

    private final ScmTenantPurgeService purgeService;

    @Value("${forgeai.security.internal-secret:}")
    private String internalSecret = "";

    @DeleteMapping("/purge/{organizationId}")
    public ResponseEntity<ScmTenantPurgeService.PurgeSummary> purgeOrganization(
            @RequestHeader(value = "X-ForgeAI-Internal", required = false) String internalHeader,
            @PathVariable UUID organizationId) {
        if (!TenantContextFilter.isValidInternalSecret(internalSecret, internalHeader)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        return ResponseEntity.ok(purgeService.purgeOrganization(organizationId, TenantContext.getUserId()));
    }
}
