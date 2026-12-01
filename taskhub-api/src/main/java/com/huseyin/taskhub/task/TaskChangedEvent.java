package com.huseyin.taskhub.task;

import java.time.Instant;

/**
 * Published inside the transaction of every successful task mutation. Listeners that talk to other systems must wait
 * for the commit ({@code @TransactionalEventListener}).
 */
public record TaskChangedEvent(
        Type type,
        Long taskId,
        Long projectId,
        String title,
        TaskStatus status,
        Long assigneeId,
        Long actorId,
        Instant occurredAt) {

    public enum Type {
        CREATED,
        UPDATED,
        ASSIGNED,
        STATUS_CHANGED,
        DELETED
    }

    static TaskChangedEvent of(Type type, Task task, Long actorId) {
        return new TaskChangedEvent(
                type,
                task.getId(),
                task.getProjectId(),
                task.getTitle(),
                task.getStatus(),
                task.getAssigneeId(),
                actorId,
                Instant.now());
    }
}
