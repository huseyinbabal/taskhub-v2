package com.huseyin.taskhub.project;

import com.huseyin.taskhub.common.NoNullCharacters;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

record CreateProjectRequest(
        @NotBlank @Size(max = 200) @NoNullCharacters String name,
        @Size(max = 5000) @NoNullCharacters String description) {}
