package com.huseyin.taskhub.notification;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

/** Tokens shaped like taskhub-api's (sub = user id, HS256), signed with the test-profile key. */
public final class TestTokens {

    /** Same value as {@code application-test.yml} in both apps. */
    public static final String SECRET = "test-only-insecure-jwt-secret-0123456789abcdef";

    private static final Map<Long, String> CACHE = new ConcurrentHashMap<>();

    private TestTokens() {}

    public static String forUser(long userId) {
        return sign(SECRET, String.valueOf(userId), Duration.ofHours(1));
    }

    /** The same token for a user on every call, for tests that compare tokens. */
    public static String forUserCached(long userId) {
        return CACHE.computeIfAbsent(userId, TestTokens::forUser);
    }

    public static String expiredForUser(long userId) {
        return sign(SECRET, String.valueOf(userId), Duration.ofHours(-1));
    }

    public static String signedWithOtherKey(long userId) {
        return sign("another-key-that-is-at-least-32-bytes-long", String.valueOf(userId), Duration.ofHours(1));
    }

    public static String withSubject(String subject) {
        return sign(SECRET, subject, Duration.ofHours(1));
    }

    public static JwtDecoder decoder() {
        return NimbusJwtDecoder.withSecretKey(key(SECRET))
                .macAlgorithm(MacAlgorithm.HS256)
                .build();
    }

    private static String sign(String secret, String subject, Duration ttl) {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .subject(subject)
                .claim("username", "user-" + subject)
                .claim("roles", List.of("MEMBER"))
                .issuedAt(now.minus(Duration.ofHours(2)))
                .expiresAt(now.plus(ttl))
                .build();
        return NimbusJwtEncoder.withSecretKey(key(secret))
                .algorithm(MacAlgorithm.HS256)
                .build()
                .encode(JwtEncoderParameters.from(
                        JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
    }

    private static SecretKeySpec key(String secret) {
        return new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }
}
