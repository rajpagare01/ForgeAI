package com.forgeai.project.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.forgeai.project.presentation.dto.ProjectLabelResponse;
import com.forgeai.project.presentation.dto.TaskResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class TaskExportService {

    private final ObjectMapper objectMapper;

    public String toCsv(List<TaskResponse> tasks) {
        StringBuilder sb = new StringBuilder();
        sb.append("taskKey,title,description,status,priority,taskType,assignee,storyPoints,estimatedHours,loggedHours,startDate,dueDate,labels,createdAt\n");
        if (tasks != null) {
            for (TaskResponse t : tasks) {
                String labelNames = t.labels() == null ? "" : t.labels().stream()
                        .map(ProjectLabelResponse::name)
                        .collect(Collectors.joining("; "));
                sb.append(csvCell(t.taskKey())).append(',')
                        .append(csvCell(t.title())).append(',')
                        .append(csvCell(t.description())).append(',')
                        .append(csvCell(t.status() != null ? t.status().name() : "")).append(',')
                        .append(csvCell(t.priority() != null ? t.priority().name() : "")).append(',')
                        .append(csvCell(t.taskType() != null ? t.taskType().name() : "")).append(',')
                        .append(csvCell(t.assigneeName())).append(',')
                        .append(csvCell(t.storyPoints() != null ? String.valueOf(t.storyPoints()) : "")).append(',')
                        .append(csvCell(t.estimatedHours() != null ? t.estimatedHours().toPlainString() : "")).append(',')
                        .append(csvCell(t.loggedHours() != null ? t.loggedHours().toPlainString() : "")).append(',')
                        .append(csvCell(t.startDate() != null ? t.startDate().toString() : "")).append(',')
                        .append(csvCell(t.dueDate() != null ? t.dueDate().toString() : "")).append(',')
                        .append(csvCell(labelNames)).append(',')
                        .append(csvCell(t.createdAt() != null ? t.createdAt().toString() : ""))
                        .append('\n');
            }
        }
        return sb.toString();
    }

    public String toJson(List<TaskResponse> tasks) {
        try {
            return objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(tasks != null ? tasks : List.of());
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to serialize tasks export as JSON", ex);
        }
    }

    /**
     * Neutralizes spreadsheet formula injection (OWASP CSV Injection) on cells
     * beginning with '=', '+', '-', '@', tab, or carriage return, and properly RFC-4180 quotes values.
     */
    public static String csvCell(String rawValue) {
        if (rawValue == null) {
            return "";
        }
        String sanitized = neutralizeFormula(rawValue);
        boolean needsQuotes = sanitized.indexOf(',') >= 0
                || sanitized.indexOf('"') >= 0
                || sanitized.indexOf('\n') >= 0
                || sanitized.indexOf('\r') >= 0;
        if (!needsQuotes) {
            return sanitized;
        }
        return "\"" + sanitized.replace("\"", "\"\"") + "\"";
    }

    public static String neutralizeFormula(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        char first = value.charAt(0);
        if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r') {
            return "'" + value;
        }
        return value;
    }
}
