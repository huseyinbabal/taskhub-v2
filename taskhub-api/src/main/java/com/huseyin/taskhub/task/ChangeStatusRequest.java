package com.huseyin.taskhub.task;

import jakarta.validation.constraints.NotNull;

record ChangeStatusRequest(@NotNull TaskStatus status) {}
