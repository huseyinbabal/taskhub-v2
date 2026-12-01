package com.huseyin.taskhub.auth;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.Locale;

/** Username and email are lower-cased before validation, so they are unique regardless of case. */
record RegisterRequest(
        @NotNull @Pattern(regexp = USERNAME_REGEXP, message = USERNAME_MESSAGE)
        String username,

        @NotBlank @Email @Size(max = 254) String email,

        @NotBlank @Size(min = 8) @MaxBytes(PASSWORD_MAX_BYTES)
        String password) {

    static final String USERNAME_REGEXP = "[a-z0-9._-]{3,50}";
    static final String USERNAME_MESSAGE = "must be 3 to 50 characters: letters, digits, '.', '_' or '-'";

    /** BCrypt refuses to hash more than this, and ignores anything beyond it when matching. */
    static final int PASSWORD_MAX_BYTES = 72;

    RegisterRequest {
        username = lowerCase(username);
        email = lowerCase(email);
    }

    static String lowerCase(String value) {
        return value == null ? null : value.toLowerCase(Locale.ROOT);
    }

    /** Keeps the password out of logs. */
    @Override
    public String toString() {
        return "RegisterRequest[username=%s, email=%s, password=***]".formatted(username, email);
    }
}
