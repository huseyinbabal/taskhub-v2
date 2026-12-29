package com.huseyin.taskhub.notification.subscription;

import com.huseyin.taskhub.proto.notification.v1.TaskEvent;
import io.grpc.Status;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** In-memory, thread-safe set of open subscriber streams (SPEC § Session 3: no database in V1). */
@Component
public class SubscriberRegistry implements MeterBinder {

    private final Set<Subscription> subscriptions = ConcurrentHashMap.newKeySet();

    /** {@code taskhub_notification_active_streams} (SPEC § Session 5). */
    @Override
    public void bindTo(MeterRegistry meters) {
        Gauge.builder("taskhub.notification.active.streams", this, SubscriberRegistry::size)
                .description("Open subscriber streams")
                .register(meters);
    }

    public void add(Subscription subscription) {
        subscriptions.add(subscription);
    }

    public void remove(Subscription subscription) {
        subscriptions.remove(subscription);
    }

    public int size() {
        return subscriptions.size();
    }

    /**
     * Hands the event to every matching stream without blocking. Streams that turn out to be gone, or that overflow
     * their buffer now, are removed.
     *
     * @return the number of streams that accepted the event
     */
    public int publish(TaskEvent event) {
        int delivered = 0;
        for (Subscription subscription : subscriptions) {
            if (!subscription.matches(event)) {
                continue;
            }
            if (subscription.offer(event)) {
                delivered++;
            } else {
                subscriptions.remove(subscription);
            }
        }
        return delivered;
    }

    /** Ends every open stream with the given status and forgets it. */
    public void closeAll(Status status) {
        for (Subscription subscription : subscriptions) {
            subscriptions.remove(subscription);
            subscription.close(status);
        }
    }

    /**
     * Runs when the context starts closing, before the gRPC server stops, so open streams end with UNAVAILABLE and
     * clients reconnect instead of waiting for the server's grace period.
     */
    @EventListener(ContextClosedEvent.class)
    public void onShutdown() {
        closeAll(Status.UNAVAILABLE.withDescription("notification-service is shutting down"));
    }
}
