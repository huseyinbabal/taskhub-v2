package com.huseyin.taskhub.task;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import org.hibernate.annotations.DynamicUpdate;

/**
 * Projects and users are referenced by id (ADR 0002). Updates write changed columns only: the database itself clears
 * {@code assignee_id} when a member leaves, and an unrelated update must not write the old value back.
 */
@Entity
@DynamicUpdate
@Table(name = "tasks")
class Task {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, updatable = false)
    private Long projectId;

    @Column(nullable = false)
    private String title;

    private String description;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private TaskStatus status;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private TaskPriority priority;

    private Long assigneeId;

    private LocalDate dueDate;

    @Version
    @Column(nullable = false)
    private int version;

    @Column(nullable = false, updatable = false)
    private Long createdBy;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    protected Task() {}

    Task(
            Long projectId,
            String title,
            String description,
            TaskPriority priority,
            Long assigneeId,
            LocalDate dueDate,
            Long createdBy) {
        this.projectId = projectId;
        this.title = title;
        this.description = description;
        this.status = TaskStatus.TODO;
        this.priority = priority;
        this.assigneeId = assigneeId;
        this.dueDate = dueDate;
        this.createdBy = createdBy;
        this.createdAt = now();
        this.updatedAt = createdAt;
    }

    void update(String title, String description, TaskPriority priority, Long assigneeId, LocalDate dueDate) {
        this.title = title;
        this.description = description;
        this.priority = priority;
        this.assigneeId = assigneeId;
        this.dueDate = dueDate;
        this.updatedAt = now();
    }

    void changeStatus(TaskStatus status) {
        this.status = status;
        this.updatedAt = now();
    }

    /** PostgreSQL keeps microseconds, so the value we return now equals the one we read back later. */
    private static Instant now() {
        return Instant.now().truncatedTo(ChronoUnit.MICROS);
    }

    Long getId() {
        return id;
    }

    Long getProjectId() {
        return projectId;
    }

    String getTitle() {
        return title;
    }

    String getDescription() {
        return description;
    }

    TaskStatus getStatus() {
        return status;
    }

    TaskPriority getPriority() {
        return priority;
    }

    Long getAssigneeId() {
        return assigneeId;
    }

    LocalDate getDueDate() {
        return dueDate;
    }

    int getVersion() {
        return version;
    }

    Long getCreatedBy() {
        return createdBy;
    }

    Instant getCreatedAt() {
        return createdAt;
    }

    Instant getUpdatedAt() {
        return updatedAt;
    }
}
