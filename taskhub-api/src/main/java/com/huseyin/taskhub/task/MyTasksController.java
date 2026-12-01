package com.huseyin.taskhub.task;

import com.huseyin.taskhub.common.PageQuery;
import com.huseyin.taskhub.common.PageResponse;
import com.huseyin.taskhub.user.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/tasks")
class MyTasksController {

    private final TaskService taskService;

    MyTasksController(TaskService taskService) {
        this.taskService = taskService;
    }

    @Operation(summary = "List the tasks assigned to the caller, newest first")
    @GetMapping
    PageResponse<TaskListItemResponse> list(
            @ParameterObject @Valid MyTasksQuery query,
            @ParameterObject @Valid PageQuery page,
            @AuthenticationPrincipal Jwt jwt) {
        return taskService.listAssignedTo(CurrentUser.from(jwt), page);
    }
}
