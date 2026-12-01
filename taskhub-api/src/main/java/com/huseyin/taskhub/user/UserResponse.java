package com.huseyin.taskhub.user;

import java.time.Instant;

/** Public view of a user. It has no password hash, by design. */
public record UserResponse(Long id, String username, String email, Role role, Instant createdAt) {

    static UserResponse from(User user) {
        return new UserResponse(user.getId(), user.getUsername(), user.getEmail(), user.getRole(), user.getCreatedAt());
    }
}
