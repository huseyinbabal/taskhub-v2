package com.huseyin.taskhub.task;

import com.huseyin.taskhub.common.ConflictException;
import com.huseyin.taskhub.common.ForbiddenException;
import com.huseyin.taskhub.common.NotFoundException;
import com.huseyin.taskhub.common.PageQuery;
import com.huseyin.taskhub.common.PageResponse;
import com.huseyin.taskhub.common.UnprocessableException;
import com.huseyin.taskhub.project.ProjectAccess;
import com.huseyin.taskhub.user.CurrentUser;
import java.time.LocalDate;
import java.util.Objects;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class TaskService {

    private final TaskRepository tasks;
    private final TaskListQuery listQuery;
    private final ProjectAccess access;
    private final ApplicationEventPublisher events;

    TaskService(TaskRepository tasks, TaskListQuery listQuery, ProjectAccess access, ApplicationEventPublisher events) {
        this.tasks = tasks;
        this.listQuery = listQuery;
        this.access = access;
        this.events = events;
    }

    @Transactional
    public TaskResponse create(Long projectId, CreateTaskRequest request, CurrentUser user) {
        access.requireMember(projectId, user);
        Task task = new Task(
                projectId,
                request.title(),
                request.description(),
                request.priority(),
                request.assigneeId(),
                request.dueDate(),
                user.id());
        return save(task, TaskChangedEvent.Type.CREATED, user);
    }

    @Transactional(readOnly = true)
    public TaskResponse get(Long projectId, Long taskId, CurrentUser user) {
        access.requireMember(projectId, user);
        return TaskResponse.from(find(projectId, taskId));
    }

    @Transactional(readOnly = true)
    public PageResponse<TaskListItemResponse> list(
            Long projectId, TaskFilter filter, PageQuery page, CurrentUser user) {
        access.requireMember(projectId, user);
        return PageResponse.from(listQuery.inProject(projectId, filter, page));
    }

    /** Needs no access check: only members can be assigned, and leaving a project unassigns. */
    @Transactional(readOnly = true)
    public PageResponse<TaskListItemResponse> listAssignedTo(CurrentUser user, PageQuery page) {
        return PageResponse.from(listQuery.assignedTo(user.id(), page));
    }

    @Transactional
    public TaskResponse update(Long projectId, Long taskId, UpdateTaskRequest request, CurrentUser user) {
        access.requireMember(projectId, user);
        Task task = find(projectId, taskId);
        if (task.getVersion() != request.version()) {
            throw new ConflictException("The task was changed since you read it. Reload it and try again.");
        }
        requireNotANewPastDate(task, request.dueDate());
        boolean reassigned = !Objects.equals(task.getAssigneeId(), request.assigneeId());
        task.update(
                request.title(), request.description(), request.priority(), request.assigneeId(), request.dueDate());
        return save(task, reassigned ? TaskChangedEvent.Type.ASSIGNED : TaskChangedEvent.Type.UPDATED, user);
    }

    @Transactional
    public TaskResponse changeStatus(Long projectId, Long taskId, TaskStatus status, CurrentUser user) {
        access.requireMember(projectId, user);
        Task task = find(projectId, taskId);
        if (task.getStatus() == status) {
            return TaskResponse.from(task);
        }
        task.changeStatus(status);
        return save(task, TaskChangedEvent.Type.STATUS_CHANGED, user);
    }

    @Transactional
    public void delete(Long projectId, Long taskId, CurrentUser user) {
        access.requireMember(projectId, user);
        Task task = find(projectId, taskId);
        if (!task.getCreatedBy().equals(user.id()) && !access.isOwnerOrAdmin(projectId, user)) {
            throw new ForbiddenException("Only the project owner or the task's creator can delete it.");
        }
        tasks.delete(task);
        tasks.flush();
        events.publishEvent(TaskChangedEvent.of(TaskChangedEvent.Type.DELETED, task, user.id()));
    }

    private Task find(Long projectId, Long taskId) {
        return tasks.findByIdAndProjectId(taskId, projectId)
                .orElseThrow(() -> new NotFoundException("Task not found."));
    }

    private static void requireNotANewPastDate(Task task, LocalDate dueDate) {
        if (dueDate != null && !dueDate.equals(task.getDueDate()) && dueDate.isBefore(LocalDate.now())) {
            throw new UnprocessableException("The new due date is in the past.");
        }
    }

    /**
     * The foreign keys are the check, not just a safety net: a separate "is the assignee a member?" query could be
     * outdated by the time the task is written. Flushing also detects a concurrent change before the event goes out.
     */
    private TaskResponse save(Task task, TaskChangedEvent.Type type, CurrentUser user) {
        try {
            tasks.saveAndFlush(task);
        } catch (DataIntegrityViolationException ex) {
            throw translate(ex);
        }
        events.publishEvent(TaskChangedEvent.of(type, task, user.id()));
        return TaskResponse.from(task);
    }

    private static RuntimeException translate(DataIntegrityViolationException ex) {
        if (ex.getCause() instanceof ConstraintViolationException violation) {
            if ("fk_tasks_assignee_member".equals(violation.getConstraintName())) {
                return new UnprocessableException("The assignee is not a member of this project.");
            }
            if ("fk_tasks_project".equals(violation.getConstraintName())) {
                return new NotFoundException("Project not found.");
            }
        }
        return ex;
    }
}
