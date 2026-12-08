package com.huseyin.taskhub.notification.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

class NotificationPropertiesTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withUserConfiguration(PropertiesConfig.class);

    @Test
    void subscriberBufferDefaultsTo256() {
        runner.run(context -> assertThat(
                        context.getBean(NotificationProperties.class).subscriberBufferSize())
                .isEqualTo(256));
    }

    @Test
    void subscriberBufferIsConfigurable() {
        runner.withPropertyValues("taskhub.notification.subscriber-buffer-size=16")
                .run(context -> assertThat(
                                context.getBean(NotificationProperties.class).subscriberBufferSize())
                        .isEqualTo(16));
    }

    @Test
    void nonPositiveSubscriberBufferFailsAtStartup() {
        runner.withPropertyValues("taskhub.notification.subscriber-buffer-size=0")
                .run(context -> assertThat(context)
                        .hasFailed()
                        .getFailure()
                        .rootCause()
                        .hasMessageContaining("subscriberBufferSize"));
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(NotificationProperties.class)
    static class PropertiesConfig {}
}
