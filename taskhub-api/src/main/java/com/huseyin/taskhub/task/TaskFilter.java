package com.huseyin.taskhub.task;

import jakarta.validation.constraints.Pattern;

/** Query parameters of the project task list. {@code sort} is {@code field} or {@code field,asc|desc}. */
record TaskFilter(
        TaskStatus status,
        Long assigneeId,
        TaskPriority priority,

        @Pattern(
                regexp = "(dueDate|createdAt|priority)(,(asc|desc))?",
                message = "must be dueDate, createdAt or priority, optionally followed by ,asc or ,desc")
        String sort) {

    static final String NEWEST_FIRST = "createdAt,desc";

    TaskFilter {
        sort = sort == null ? NEWEST_FIRST : sort;
    }
}
