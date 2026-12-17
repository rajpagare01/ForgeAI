package com.forgeai.project.presentation.controller;

import com.forgeai.project.application.service.GlobalSearchService;
import com.forgeai.project.infrastructure.security.TenantContext;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/search")
@RequiredArgsConstructor
public class GlobalSearchController {

    private final GlobalSearchService globalSearchService;

    @GetMapping
    public ResponseEntity<GlobalSearchService.GlobalSearchResponse> search(
            @RequestParam(name = "q", defaultValue = "") String query,
            @RequestParam(name = "types", required = false) String types,
            @RequestParam(defaultValue = "20") int limit) {
        return ResponseEntity.ok(globalSearchService.search(
                TenantContext.getOrganizationId(),
                TenantContext.getWorkspaceId(),
                TenantContext.getUserId(),
                query,
                types,
                limit
        ));
    }
}
