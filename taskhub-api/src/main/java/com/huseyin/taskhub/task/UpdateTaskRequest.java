package com.huseyin.taskhub.task;

import com.huseyin.taskhub.common.NoNullCharacters;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

/**
 * Full replacement of the editable fields: missing optional ones are cleared. The status has its own endpoint.
 * {@code version} is the version the client last read.
 */
record UpdateTaskRequest(
        @NotBlank @Size(max = 200) @NoNullCharacters String title,
        @Size(max = 5000) @NoNullCharacters String description,
        @NotNull TaskPriority priority,
        Long assigneeId,
        // No @FutureOrPresent: an overdue task must stay editable. TaskService checks new dates.
        @MaxYear(9999) LocalDate dueDate,
        @NotNull Integer version) {}
