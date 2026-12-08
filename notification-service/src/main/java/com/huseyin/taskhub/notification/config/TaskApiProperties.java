package com.huseyin.taskhub.notification.config;

import java.net.URI;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Where taskhub-api runs, for the subscriber membership check (ADR 0003).
 *
 * @param baseUrl e.g. {@code http://taskhub-api:8080} in the cluster
 * @param timeout connect and read timeout for one membership request
 */
@ConfigurationProperties("taskhub.task-api")
public record TaskApiProperties(
        @DefaultValue("http://localhost:8080") URI baseUrl,
        @DefaultValue("2s") Duration timeout) {}
