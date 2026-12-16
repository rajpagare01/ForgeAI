package com.forgeai.project.application.service;

import com.forgeai.project.domain.model.*;
import com.forgeai.project.domain.repository.SprintRepository;
import com.forgeai.project.domain.repository.TaskActivityLogRepository;
import com.forgeai.project.domain.repository.TaskRepository;
import com.forgeai.project.presentation.dto.ProjectAnalyticsResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Service
@RequiredArgsConstructor
public class ProjectAnalyticsService {

    private final TaskApplicationService taskApplicationService;
    private final TaskRepository taskRepository;
    private final SprintRepository sprintRepository;
    private final TaskActivityLogRepository activityLogRepository;

    @Transactional(readOnly = true)
    public ProjectAnalyticsResponse getAnalytics(UUID organizationId, UUID projectId, UUID userId) {
        Project project = taskApplicationService.resolveProject(organizationId, projectId, userId);

        List<Task> tasks = project.getOrganizationId() != null
                ? taskRepository.findAllByOrganizationIdAndProjectId(project.getOrganizationId(), project.getId())
                : taskRepository.findAllByProjectId(project.getId());
        List<Sprint> sprints = sprintRepository.findAllByProjectId(project.getId());
        List<TaskActivityLog> activityLogs = activityLogRepository.findAllByProjectId(project.getId());

        Instant now = Instant.now();
        long totalTasks = tasks.size();
        long completedTasks = 0;
        long overdueCount = 0;

        Map<UUID, Instant> inProgressAtByTask = new HashMap<>();
        Map<UUID, Instant> doneAtByTask = new HashMap<>();
        for (TaskActivityLog log : activityLogs) {
            if ("status".equals(log.getFieldName())) {
                if ("IN_PROGRESS".equals(log.getNewValue())) {
                    inProgressAtByTask.merge(log.getTaskId(), log.getCreatedAt(), (a, b) -> a.isBefore(b) ? a : b);
                } else if ("DONE".equals(log.getNewValue())) {
                    doneAtByTask.merge(log.getTaskId(), log.getCreatedAt(), (a, b) -> a.isAfter(b) ? a : b);
                }
            }
        }

        double cycleSumHours = 0.0;
        int cycleSamples = 0;
        double leadSumHours = 0.0;
        int leadSamples = 0;

        for (Task t : tasks) {
            if (t.getStatus() == TaskStatus.DONE) {
                completedTasks++;
                Instant doneTime = doneAtByTask.getOrDefault(t.getId(), t.getUpdatedAt());
                if (t.getCreatedAt() != null && doneTime != null && !doneTime.isBefore(t.getCreatedAt())) {
                    leadSumHours += Duration.between(t.getCreatedAt(), doneTime).toMinutes() / 60.0;
                    leadSamples++;
                }
                Instant startedTime = inProgressAtByTask.get(t.getId());
                if (startedTime != null && doneTime != null && !doneTime.isBefore(startedTime)) {
                    cycleSumHours += Duration.between(startedTime, doneTime).toMinutes() / 60.0;
                    cycleSamples++;
                }
            } else if (t.getDueDate() != null && t.getDueDate().isBefore(now)) {
                overdueCount++;
            }
        }

        Double avgCycleTimeHours = cycleSamples > 0 ? roundTwoDecimals(cycleSumHours / cycleSamples) : null;
        Double avgLeadTimeHours = leadSamples > 0 ? roundTwoDecimals(leadSumHours / leadSamples) : null;

        // Velocity series across project sprints
        Map<UUID, List<Task>> tasksBySprint = new HashMap<>();
        for (Task t : tasks) {
            if (t.getSprintId() != null) {
                tasksBySprint.computeIfAbsent(t.getSprintId(), ignored -> new ArrayList<>()).add(t);
            }
        }
        List<ProjectAnalyticsResponse.SprintVelocityPoint> velocitySeries = sprints.stream()
                .map(sprint -> {
                    List<Task> sTasks = tasksBySprint.getOrDefault(sprint.getId(), List.of());
                    int committedPts = 0;
                    int completedPts = 0;
                    int doneCount = 0;
                    for (Task t : sTasks) {
                        int pts = t.getStoryPoints() != null ? t.getStoryPoints() : 1;
                        committedPts += pts;
                        if (t.getStatus() == TaskStatus.DONE) {
                            doneCount++;
                            completedPts += pts;
                        }
                    }
                    return new ProjectAnalyticsResponse.SprintVelocityPoint(
                            sprint.getId(),
                            sprint.getName(),
                            sprint.getStatus().name(),
                            committedPts,
                            completedPts,
                            sTasks.size(),
                            doneCount
                    );
                })
                .toList();

        Sprint focusSprint = sprints.stream()
                .filter(s -> s.getStatus() == SprintStatus.ACTIVE)
                .findFirst()
                .orElse(sprints.isEmpty() ? null : sprints.get(0));

        List<ProjectAnalyticsResponse.BurndownPoint> burndownSeries = focusSprint != null
                ? buildBurndownSeries(focusSprint, tasksBySprint.getOrDefault(focusSprint.getId(), List.of()), doneAtByTask)
                : List.of();

        // Workload distribution by assignee
        List<UUID> assigneeIds = tasks.stream()
                .map(Task::getAssigneeId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        Map<UUID, String> namesById = taskApplicationService.resolveAssigneeDisplayNames(assigneeIds);

        Map<UUID, List<Task>> byAssignee = new LinkedHashMap<>();
        List<Task> unassigned = new ArrayList<>();
        for (Task t : tasks) {
            if (t.getAssigneeId() == null) {
                unassigned.add(t);
            } else {
                byAssignee.computeIfAbsent(t.getAssigneeId(), ignored -> new ArrayList<>()).add(t);
            }
        }

        List<ProjectAnalyticsResponse.AssigneeWorkloadItem> workload = new ArrayList<>();
        for (Map.Entry<UUID, List<Task>> entry : byAssignee.entrySet()) {
            UUID aid = entry.getKey();
            workload.add(toWorkloadItem(aid, namesById.getOrDefault(aid, "Member"), entry.getValue()));
        }
        if (!unassigned.isEmpty()) {
            workload.add(toWorkloadItem(null, "Unassigned", unassigned));
        }

        return new ProjectAnalyticsResponse(
                project.getId(),
                totalTasks,
                completedTasks,
                overdueCount,
                avgCycleTimeHours,
                avgLeadTimeHours,
                focusSprint != null ? focusSprint.getId() : null,
                focusSprint != null ? focusSprint.getName() : null,
                velocitySeries,
                burndownSeries,
                workload,
                now
        );
    }

    private List<ProjectAnalyticsResponse.BurndownPoint> buildBurndownSeries(
            Sprint sprint,
            List<Task> sprintTasks,
            Map<UUID, Instant> doneAtByTask) {
        LocalDate start = (sprint.getStartDate() != null ? sprint.getStartDate() : sprint.getCreatedAt())
                .atZone(ZoneOffset.UTC).toLocalDate();
        LocalDate end = sprint.getEndDate() != null
                ? sprint.getEndDate().atZone(ZoneOffset.UTC).toLocalDate()
                : start.plusDays(13);
        if (end.isBefore(start)) {
            end = start.plusDays(1);
        }
        long days = ChronoUnit.DAYS.between(start, end);
        if (days > 60) {
            end = start.plusDays(60);
            days = 60;
        }

        int totalPoints = 0;
        for (Task t : sprintTasks) {
            totalPoints += (t.getStoryPoints() != null ? t.getStoryPoints() : 1);
        }

        List<ProjectAnalyticsResponse.BurndownPoint> points = new ArrayList<>();
        for (long d = 0; d <= days; d++) {
            LocalDate current = start.plusDays(d);
            Instant cutoff = current.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC);
            double ideal = days == 0 ? 0.0 : roundTwoDecimals(totalPoints * (1.0 - (double) d / days));

            int burned = 0;
            for (Task t : sprintTasks) {
                if (t.getStatus() == TaskStatus.DONE) {
                    Instant doneTime = doneAtByTask.getOrDefault(t.getId(), t.getUpdatedAt());
                    if (doneTime != null && !doneTime.isAfter(cutoff)) {
                        burned += (t.getStoryPoints() != null ? t.getStoryPoints() : 1);
                    }
                }
            }
            points.add(new ProjectAnalyticsResponse.BurndownPoint(
                    current.toString(),
                    ideal,
                    Math.max(0.0, totalPoints - burned)
            ));
        }
        return points;
    }

    private ProjectAnalyticsResponse.AssigneeWorkloadItem toWorkloadItem(
            UUID assigneeId,
            String name,
            List<Task> assignedTasks) {
        int todo = 0;
        int inProg = 0;
        int done = 0;
        int points = 0;
        for (Task t : assignedTasks) {
            points += (t.getStoryPoints() != null ? t.getStoryPoints() : 0);
            if (t.getStatus() == TaskStatus.TODO) {
                todo++;
            } else if (t.getStatus() == TaskStatus.DONE) {
                done++;
            } else {
                inProg++;
            }
        }
        return new ProjectAnalyticsResponse.AssigneeWorkloadItem(
                assigneeId, name, assignedTasks.size(), todo, inProg, done, points);
    }

    private double roundTwoDecimals(double val) {
        return Math.round(val * 100.0) / 100.0;
    }
}
