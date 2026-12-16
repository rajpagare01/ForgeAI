package com.forgeai.testing.domain.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TestSuite {
    private UUID id;
    private UUID organizationId;
    private UUID workspaceId;
    private String scope;
    private UUID repositoryId;
    private String name;
    private String framework;
    private String description;
    private List<String> tags;
    private String priority;
    private String executionType;
    private Integer version;
    private Instant createdAt;
    private Instant updatedAt;
    private Instant deletedAt;
}
