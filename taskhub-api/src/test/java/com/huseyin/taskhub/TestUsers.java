package com.huseyin.taskhub;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** Users for integration tests, inserted directly so that tests don't pay for BCrypt. */
public final class TestUsers {

    private TestUsers() {}

    public static long insert(JdbcTemplate jdbc) {
        String name = "t" + UUID.randomUUID().toString().substring(0, 8);
        return jdbc.queryForObject("""
                INSERT INTO users (username, email, password_hash, role, created_at)
                VALUES (?, ?, 'unused', 'MEMBER', now()) RETURNING id
                """, Long.class, name, name + "@example.com");
    }

    public static RequestPostProcessor as(long userId) {
        return token(userId, "MEMBER");
    }

    public static RequestPostProcessor asAdmin(long userId) {
        return token(userId, "ADMIN");
    }

    private static RequestPostProcessor token(long userId, String role) {
        return jwt().jwt(token -> token.subject(String.valueOf(userId)).claim("roles", List.of(role)));
    }
}
