package com.huseyin.taskhub.notification;

import com.huseyin.taskhub.config.NotificationClientProperties;
import com.huseyin.taskhub.proto.notification.v1.NotificationServiceGrpc.NotificationServiceBlockingStub;
import com.huseyin.taskhub.task.TaskChangedEvent;
import io.grpc.Status;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Tells notification-service about task changes, best effort (SPEC § Session 3, client behaviour): only after the
 * transaction commits, with a deadline on every call, and a failure is logged and counted but never reaches the REST
 * caller.
 */
@Component
class TaskEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(TaskEventPublisher.class);

    private final NotificationServiceBlockingStub notifications;
    private final NotificationClientProperties properties;
    private final MeterRegistry meters;

    TaskEventPublisher(
            NotificationServiceBlockingStub notifications,
            NotificationClientProperties properties,
            MeterRegistry meters) {
        this.notifications = notifications;
        this.properties = properties;
        this.meters = meters;
        // The usual failures exist from the start at 0. A series that first appears at 1 has no increase for rate().
        failures(Status.Code.UNAVAILABLE);
        failures(Status.Code.DEADLINE_EXCEEDED);
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    void onTaskChanged(TaskChangedEvent change) {
        try {
            notifications
                    .withDeadlineAfter(properties.deadline().toMillis(), TimeUnit.MILLISECONDS)
                    .publishTaskEvent(TaskEventMapper.toProto(change));
        } catch (RuntimeException e) {
            Status.Code code = Status.fromThrowable(e).getCode();
            log.warn(
                    "Could not notify about {} of task {} in project {}: {}",
                    change.type(),
                    change.taskId(),
                    change.projectId(),
                    code);
            failures(code).increment();
        }
    }

    private Counter failures(Status.Code reason) {
        return Counter.builder("taskhub.notification.publish.failures")
                .description("Task events that could not be handed to notification-service")
                .tag("reason", reason.name())
                .register(meters);
    }
}
