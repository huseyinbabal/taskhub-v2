package com.huseyin.taskhub.task;

import com.huseyin.taskhub.common.NotFoundException;
import com.huseyin.taskhub.common.PageQuery;
import com.huseyin.taskhub.common.PageResponse;
import com.huseyin.taskhub.common.UnprocessableException;
import com.huseyin.taskhub.project.ProjectAccess;
import com.huseyin.taskhub.user.CurrentUser;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class TaskService {

    private final TaskRepository tasks;
    private final TaskListQuery listQuery;
    private final ProjectAccess access;

    TaskService(TaskRepository tasks, TaskListQuery listQuery, ProjectAccess access) {
        this.tasks = tasks;
        this.listQuery = listQuery;
        this.access = access;
    }

    @Transactional
    public TaskResponse create(Long projectId, CreateTaskRequest request, CurrentUser user) {
        access.requireMember(projectId, user);
        return save(new Task(
                projectId,
                request.title(),
                request.description(),
                request.priority(),
                request.assigneeId(),
                request.dueDate(),
                user.id()));
    }

    @Transactional(readOnly = true)
    public TaskResponse get(Long projectId, Long taskId, CurrentUser user) {
        access.requireMember(projectId, user);
        return tasks.findByIdAndProjectId(taskId, projectId)
                .map(TaskResponse::from)
                .orElseThrow(() -> new NotFoundException("Task not found."));
    }

    @Transactional(readOnly = true)
    public PageResponse<TaskListItemResponse> list(
            Long projectId, TaskFilter filter, PageQuery page, CurrentUser user) {
        access.requireMember(projectId, user);
        return PageResponse.from(listQuery.inProject(projectId, filter, page));
    }

    /**
     * The foreign keys are the check, not just a safety net: a separate "is the assignee a member?" query could be
     * outdated by the time the task is written.
     */
    private TaskResponse save(Task task) {
        try {
            return TaskResponse.from(tasks.saveAndFlush(task));
        } catch (DataIntegrityViolationException ex) {
            if (ex.getCause() instanceof ConstraintViolationException violation) {
                if ("fk_tasks_assignee_member".equals(violation.getConstraintName())) {
                    throw new UnprocessableException("The assignee is not a member of this project.");
                }
                if ("fk_tasks_project".equals(violation.getConstraintName())) {
                    throw new NotFoundException("Project not found.");
                }
            }
            throw ex;
        }
    }
}
