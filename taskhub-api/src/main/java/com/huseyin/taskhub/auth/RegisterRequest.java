package com.huseyin.taskhub.auth;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.Locale;

/** Username and email are lower-cased before validation, so they are unique regardless of case. */
record RegisterRequest(
        @NotNull
        @Pattern(regexp = "[a-z0-9._-]{3,50}", message = "must be 3 to 50 characters: letters, digits, '.', '_' or '-'")
        String username,

        @NotBlank @Email @Size(max = 254) String email,
        // BCrypt rejects input over 72 bytes.
        @NotBlank @Size(min = 8) @MaxBytes(72) String password) {

    RegisterRequest {
        username = lowerCase(username);
        email = lowerCase(email);
    }

    private static String lowerCase(String value) {
        return value == null ? null : value.toLowerCase(Locale.ROOT);
    }

    /** Keeps the password out of logs. */
    @Override
    public String toString() {
        return "RegisterRequest[username=%s, email=%s, password=***]".formatted(username, email);
    }
}
