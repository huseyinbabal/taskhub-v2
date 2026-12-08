package com.huseyin.taskhub.notification.config;

import java.nio.charset.StandardCharsets;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Key that verifies subscriber tokens: the same HS256 key taskhub-api signs with. It only ever comes from the
 * {@code JWT_SECRET} environment variable (see application.yml).
 */
@ConfigurationProperties("taskhub.security.jwt")
public record JwtProperties(String secret) {

    public JwtProperties {
        if (secret == null || secret.isBlank()) {
            throw new IllegalArgumentException(
                    "taskhub.security.jwt.secret must be set via the JWT_SECRET environment variable");
        }
        if (secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalArgumentException(
                    "taskhub.security.jwt.secret must be at least 32 bytes (256 bits) for HS256");
        }
    }

    @Override
    public String toString() {
        return "JwtProperties[secret=****]";
    }
}
