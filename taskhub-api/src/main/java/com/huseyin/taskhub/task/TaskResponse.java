package com.huseyin.taskhub.task;

import java.time.Instant;
import java.time.LocalDate;

record TaskResponse(
        Long id,
        Long projectId,
        String title,
        String description,
        TaskStatus status,
        TaskPriority priority,
        Long assigneeId,
        LocalDate dueDate,
        int version,
        Long createdBy,
        Instant createdAt,
        Instant updatedAt) {

    static TaskResponse from(Task task) {
        return new TaskResponse(
                task.getId(),
                task.getProjectId(),
                task.getTitle(),
                task.getDescription(),
                task.getStatus(),
                task.getPriority(),
                task.getAssigneeId(),
                task.getDueDate(),
                task.getVersion(),
                task.getCreatedBy(),
                task.getCreatedAt(),
                task.getUpdatedAt());
    }
}
