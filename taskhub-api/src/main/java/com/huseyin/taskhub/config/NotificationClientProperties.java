package com.huseyin.taskhub.config;

import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Client side of notification-service. The address is Spring gRPC's {@code
 * spring.grpc.client.channel.notification.target}.
 *
 * @param deadline per-call deadline for PublishTaskEvent (SPEC § Session 3: default 500 ms)
 */
@Validated
@ConfigurationProperties("taskhub.notification")
public record NotificationClientProperties(
        @NotNull @DefaultValue("500ms") Duration deadline) {}
