package com.huseyin.taskhub.task;

import com.huseyin.taskhub.common.NoNullCharacters;
import jakarta.validation.constraints.FutureOrPresent;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

record CreateTaskRequest(
        @NotBlank @Size(max = 200) @NoNullCharacters String title,
        @Size(max = 5000) @NoNullCharacters String description,
        @NotNull TaskPriority priority,
        Long assigneeId,
        @FutureOrPresent @MaxYear(9999) LocalDate dueDate) {}
