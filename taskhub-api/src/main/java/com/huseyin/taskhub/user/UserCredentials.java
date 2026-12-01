package com.huseyin.taskhub.user;

/** What the login check needs. Never serialize this: {@link UserResponse} is the public view. */
public record UserCredentials(Long id, String username, Role role, String passwordHash) {

    static UserCredentials from(User user) {
        return new UserCredentials(user.getId(), user.getUsername(), user.getRole(), user.getPasswordHash());
    }

    @Override
    public String toString() {
        return "UserCredentials[id=%d, username=%s, role=%s, passwordHash=***]".formatted(id, username, role);
    }
}
