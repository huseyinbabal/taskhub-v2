package com.huseyin.taskhub.task;

import com.huseyin.taskhub.common.PageQuery;
import com.huseyin.taskhub.common.PageResponse;
import com.huseyin.taskhub.user.CurrentUser;
import jakarta.validation.Valid;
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

    @GetMapping
    PageResponse<TaskListItemResponse> list(
            @Valid MyTasksQuery query, @Valid PageQuery page, @AuthenticationPrincipal Jwt jwt) {
        return taskService.listAssignedTo(CurrentUser.from(jwt), page);
    }
}
