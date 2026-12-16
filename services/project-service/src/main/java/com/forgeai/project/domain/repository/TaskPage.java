package com.forgeai.project.domain.repository;

import com.forgeai.project.domain.model.Task;

import java.util.List;

public record TaskPage(
        List<Task> items,
        long totalCount,
        int page,
        int size,
        int totalPages
) {
}
