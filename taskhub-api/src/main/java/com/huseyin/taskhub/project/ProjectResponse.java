package com.huseyin.taskhub.project;

import java.time.Instant;

record ProjectResponse(Long id, String name, String description, Long ownerId, Instant createdAt, Instant updatedAt) {

    static ProjectResponse from(Project project) {
        return new ProjectResponse(
                project.getId(),
                project.getName(),
                project.getDescription(),
                project.getOwnerId(),
                project.getCreatedAt(),
                project.getUpdatedAt());
    }
}
