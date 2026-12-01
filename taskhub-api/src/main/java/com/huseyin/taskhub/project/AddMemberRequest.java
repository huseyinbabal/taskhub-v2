package com.huseyin.taskhub.project;

import jakarta.validation.constraints.NotNull;

record AddMemberRequest(@NotNull Long userId) {}
