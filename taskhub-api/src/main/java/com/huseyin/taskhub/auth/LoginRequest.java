package com.huseyin.taskhub.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/** The username is lower-cased, as it is at registration. */
record LoginRequest(
        @NotNull @Pattern(regexp = RegisterRequest.USERNAME_REGEXP, message = RegisterRequest.USERNAME_MESSAGE)
        String username,

        @NotBlank String password) {

    LoginRequest {
        username = RegisterRequest.lowerCase(username);
    }

    /** Keeps the password out of logs. */
    @Override
    public String toString() {
        return "LoginRequest[username=%s, password=***]".formatted(username);
    }
}
