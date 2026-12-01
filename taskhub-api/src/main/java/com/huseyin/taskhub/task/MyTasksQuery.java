package com.huseyin.taskhub.task;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

record MyTasksQuery(
        @NotNull @Pattern(regexp = "me", message = "must be 'me'")
        String assignee) {}
