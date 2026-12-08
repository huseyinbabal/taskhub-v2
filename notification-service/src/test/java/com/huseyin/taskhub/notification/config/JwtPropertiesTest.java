package com.huseyin.taskhub.notification.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

/** The subscriber JWT key comes from JWT_SECRET only, and startup fails fast without a usable one. */
class JwtPropertiesTest {

    // Any profile but "test", whose application-test.yml supplies a throwaway secret.
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withPropertyValues("spring.profiles.active=prod")
            .withUserConfiguration(PropertiesConfig.class);

    @BeforeAll
    static void requireNoJwtSecretInEnvironment() {
        assumeTrue(System.getenv("JWT_SECRET") == null, "JWT_SECRET is set in this shell; unset it to run this test");
    }

    @Test
    void missingSecretFailsNamingTheVariable() {
        runner.run(context ->
                assertThat(context).hasFailed().getFailure().rootCause().hasMessageContaining("JWT_SECRET"));
    }

    @Test
    void tooShortSecretFails() {
        runner.withPropertyValues("JWT_SECRET=too-short")
                .run(context ->
                        assertThat(context).hasFailed().getFailure().rootCause().hasMessageContaining("256 bits"));
    }

    @Test
    void secretFromTheEnvironmentIsUsedAndMaskedInToString() {
        String secret = "0123456789abcdef0123456789abcdef";
        runner.withPropertyValues("JWT_SECRET=" + secret).run(context -> {
            JwtProperties jwt = context.getBean(JwtProperties.class);
            assertThat(jwt.secret()).isEqualTo(secret);
            assertThat(jwt.toString()).doesNotContain(secret);
        });
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(JwtProperties.class)
    static class PropertiesConfig {}
}
