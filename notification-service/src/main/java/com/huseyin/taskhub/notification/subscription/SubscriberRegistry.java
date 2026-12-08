package com.huseyin.taskhub.notification.subscription;

import com.huseyin.taskhub.proto.notification.v1.TaskEvent;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/** In-memory, thread-safe set of open subscriber streams (SPEC § Session 3: no database in V1). */
@Component
public class SubscriberRegistry {

    private final Set<Subscription> subscriptions = ConcurrentHashMap.newKeySet();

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
     * Hands the event to every matching stream. Streams that turn out to be gone are removed.
     *
     * @return the number of streams the event was delivered to
     */
    public int publish(TaskEvent event) {
        int delivered = 0;
        for (Subscription subscription : subscriptions) {
            if (!subscription.matches(event)) {
                continue;
            }
            if (subscription.send(event)) {
                delivered++;
            } else {
                subscriptions.remove(subscription);
            }
        }
        return delivered;
    }
}
