package com.forgeai.testing.infrastructure.persistence.entity;

import jakarta.persistence.*;
import lombok.*;
import org.springframework.data.domain.Persistable;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "test_cases", indexes = {
        @Index(name = "idx_test_cases_req", columnList = "organization_id, requirement_key")
})
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TestCaseJpaEntity implements Persistable<UUID> {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "organization_id")
    private UUID organizationId;

    @Column(name = "workspace_id")
    private UUID workspaceId;

    @Column(name = "scope", length = 32)
    @Builder.Default
    private String scope = "ORGANIZATION";

    @Column(name = "suite_id", nullable = false)
    private UUID suiteId;

    @Column(name = "name", nullable = false, length = 500)
    private String name;

    @Column(name = "classname", length = 500)
    private String classname;

    @Column(name = "requirement_key", length = 32)
    private String requirementKey;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Column(name = "tags_json", columnDefinition = "TEXT")
    @Builder.Default
    private String tagsJson = "[]";

    @Column(name = "priority", length = 16)
    @Builder.Default
    private String priority = "MEDIUM";

    @Column(name = "execution_type", nullable = false, length = 24)
    @Builder.Default
    private String executionType = "AUTOMATED";

    @Column(name = "steps_json", columnDefinition = "TEXT")
    @Builder.Default
    private String stepsJson = "[]";

    @Column(name = "expected_result", columnDefinition = "TEXT")
    private String expectedResult;

    @Version
    @Column(name = "version", nullable = false)
    @Builder.Default
    private Integer version = 1;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    @Override
    public boolean isNew() {
        return id == null;
    }

    @PrePersist
    public void prePersist() {
        Instant now = Instant.now();
        if (createdAt == null) createdAt = now;
        if (updatedAt == null) updatedAt = now;
        if (tagsJson == null) tagsJson = "[]";
        if (stepsJson == null) stepsJson = "[]";
        if (priority == null) priority = "MEDIUM";
        if (executionType == null) executionType = "AUTOMATED";
        if (version == null) version = 1;
    }

    @PreUpdate
    public void preUpdate() {
        updatedAt = Instant.now();
    }
}
