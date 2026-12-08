package com.huseyin.taskhub.notification.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * @param subscriberBufferSize events held per subscriber stream while the client isn't reading. When it overflows, the
 *     stream ends with RESOURCE_EXHAUSTED (SPEC § Session 3).
 */
@ConfigurationProperties("taskhub.notification")
public record NotificationProperties(@DefaultValue("256") int subscriberBufferSize) {

    public NotificationProperties {
        if (subscriberBufferSize < 1) {
            throw new IllegalArgumentException(
                    "taskhub.notification.subscriberBufferSize must be at least 1, was " + subscriberBufferSize);
        }
    }
}
