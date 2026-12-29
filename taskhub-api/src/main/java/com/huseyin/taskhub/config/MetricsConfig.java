package com.huseyin.taskhub.config;

import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.config.NamingConvention;
import org.springframework.boot.micrometer.metrics.autoconfigure.MeterRegistryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class MetricsConfig {

    /**
     * Prometheus reserves the suffix {@code _created}, so Micrometer would expose {@code taskhub.tasks.created} as
     * {@code taskhub_tasks_total}. This keeps the name the SPEC gives it: {@code taskhub_tasks_created_total}.
     */
    @Bean
    MeterRegistryCustomizer<MeterRegistry> keepTasksCreatedName() {
        return registry -> {
            NamingConvention standard = registry.config().namingConvention();
            registry.config().namingConvention(new NamingConvention() {
                @Override
                public String name(String name, Meter.Type type, String baseUnit) {
                    return name.equals("taskhub.tasks.created")
                            ? "taskhub_tasks_created_total"
                            : standard.name(name, type, baseUnit);
                }

                @Override
                public String tagKey(String key) {
                    return standard.tagKey(key);
                }

                @Override
                public String tagValue(String value) {
                    return standard.tagValue(value);
                }
            });
        };
    }
}
