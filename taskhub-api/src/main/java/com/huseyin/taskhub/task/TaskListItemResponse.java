package com.huseyin.taskhub.task;

import java.time.Instant;
import java.time.LocalDate;

/** One row of a task list: a task plus the names a list shows, read in a single query. */
record TaskListItemResponse(
        Long id,
        Long projectId,
        String projectName,
        String title,
        String description,
        TaskStatus status,
        TaskPriority priority,
        Long assigneeId,
        String assigneeUsername,
        LocalDate dueDate,
        int version,
        Long createdBy,
        Instant createdAt,
        Instant updatedAt) {}
