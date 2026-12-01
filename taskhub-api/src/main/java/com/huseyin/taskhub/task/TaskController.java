package com.huseyin.taskhub.task;

import com.huseyin.taskhub.common.PageQuery;
import com.huseyin.taskhub.common.PageResponse;
import com.huseyin.taskhub.user.CurrentUser;
import jakarta.validation.Valid;
import java.net.URI;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/projects/{projectId}/tasks")
class TaskController {

    private final TaskService taskService;

    TaskController(TaskService taskService) {
        this.taskService = taskService;
    }

    @PostMapping
    ResponseEntity<TaskResponse> create(
            @PathVariable Long projectId,
            @Valid @RequestBody CreateTaskRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        TaskResponse created = taskService.create(projectId, request, CurrentUser.from(jwt));
        URI location = URI.create("/api/v1/projects/%d/tasks/%d".formatted(projectId, created.id()));
        return ResponseEntity.created(location).body(created);
    }

    @GetMapping
    PageResponse<TaskListItemResponse> list(
            @PathVariable Long projectId,
            @Valid TaskFilter filter,
            @Valid PageQuery page,
            @AuthenticationPrincipal Jwt jwt) {
        return taskService.list(projectId, filter, page, CurrentUser.from(jwt));
    }

    @GetMapping("/{taskId}")
    TaskResponse get(@PathVariable Long projectId, @PathVariable Long taskId, @AuthenticationPrincipal Jwt jwt) {
        return taskService.get(projectId, taskId, CurrentUser.from(jwt));
    }
}
