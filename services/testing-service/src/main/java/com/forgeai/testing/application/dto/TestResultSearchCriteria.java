package com.forgeai.testing.application.dto;

import com.forgeai.testing.domain.model.TestResultStatus;
import lombok.Builder;

import java.util.UUID;

@Builder
public record TestResultSearchCriteria(
        TestResultStatus status,
        UUID suiteId,
        String query,
        Boolean flakyOnly,
        Integer page,
        Integer size,
        String sortBy,
        String sortDir
) {
    public boolean hasQueryOrPagination() {
        return status != null
                || suiteId != null
                || (query != null && !query.isBlank())
                || Boolean.TRUE.equals(flakyOnly)
                || page != null
                || size != null
                || (sortBy != null && !sortBy.isBlank())
                || (sortDir != null && !sortDir.isBlank());
    }
}
