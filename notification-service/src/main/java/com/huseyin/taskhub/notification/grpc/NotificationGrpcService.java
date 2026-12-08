package com.huseyin.taskhub.notification.grpc;

import com.huseyin.taskhub.notification.config.NotificationProperties;
import com.huseyin.taskhub.notification.membership.ProjectMembership;
import com.huseyin.taskhub.notification.subscription.SubscriberRegistry;
import com.huseyin.taskhub.notification.subscription.Subscription;
import com.huseyin.taskhub.notification.subscription.SubscriptionFilter;
import com.huseyin.taskhub.proto.notification.v1.NotificationServiceGrpc;
import com.huseyin.taskhub.proto.notification.v1.PublishAck;
import com.huseyin.taskhub.proto.notification.v1.SubscribeRequest;
import com.huseyin.taskhub.proto.notification.v1.TaskEvent;
import com.huseyin.taskhub.proto.notification.v1.TaskEventType;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.ServerCallStreamObserver;
import io.grpc.stub.StreamObserver;
import java.util.Set;
import org.springframework.grpc.server.service.GrpcService;

/**
 * Publish fans out to the matching open streams; subscribe keeps a stream open until the client cancels. Subscribers are
 * authenticated by {@link JwtAuthInterceptor} and only see projects they belong to (ADR 0003). Caller identity for
 * publish comes from Istio mTLS, not from this class (SPEC § Session 3).
 */
@GrpcService
public class NotificationGrpcService extends NotificationServiceGrpc.NotificationServiceImplBase {

    private final SubscriberRegistry registry;
    private final NotificationProperties properties;
    private final ProjectMembership membership;

    public NotificationGrpcService(
            SubscriberRegistry registry, NotificationProperties properties, ProjectMembership membership) {
        this.registry = registry;
        this.properties = properties;
        this.membership = membership;
    }

    @Override
    public void publishTaskEvent(TaskEvent event, StreamObserver<PublishAck> response) {
        String problem = validate(event);
        if (problem != null) {
            response.onError(Status.INVALID_ARGUMENT.withDescription(problem).asRuntimeException());
            return;
        }
        int delivered = registry.publish(event);
        response.onNext(PublishAck.newBuilder()
                .setEventId(event.getEventId())
                .setDeliveredCount(delivered)
                .build());
        response.onCompleted();
    }

    @Override
    public void subscribeTaskEvents(SubscribeRequest request, StreamObserver<TaskEvent> response) {
        String problem = validate(request);
        if (problem != null) {
            response.onError(Status.INVALID_ARGUMENT.withDescription(problem).asRuntimeException());
            return;
        }
        AuthenticatedSubscriber subscriber = AuthenticatedSubscriber.current();
        if (subscriber == null) {
            // JwtAuthInterceptor runs first; this only guards against a wiring mistake.
            response.onError(Status.UNAUTHENTICATED.asRuntimeException());
            return;
        }
        Set<Long> allowedProjects;
        try {
            allowedProjects = membership.allowedProjects(subscriber.token(), Set.copyOf(request.getProjectIdsList()));
        } catch (StatusRuntimeException e) {
            // Status only: the cause may carry task-api details the client shouldn't see.
            response.onError(e.getStatus().withCause(null).asRuntimeException());
            return;
        }
        SubscriptionFilter filter =
                new SubscriptionFilter(allowedProjects, request.hasAssigneeId() ? request.getAssigneeId() : null);
        ServerCallStreamObserver<TaskEvent> stream = (ServerCallStreamObserver<TaskEvent>) response;
        Subscription subscription = new Subscription(filter, stream, properties.subscriberBufferSize());
        // Register the handler before adding, so a cancel can never leave the subscription behind.
        stream.setOnCancelHandler(() -> registry.remove(subscription));
        registry.add(subscription);
    }

    private static String validate(TaskEvent event) {
        if (event.getEventId().isBlank()) {
            return "event_id is required";
        }
        if (event.getType() == TaskEventType.TASK_EVENT_TYPE_UNSPECIFIED
                || event.getType() == TaskEventType.UNRECOGNIZED) {
            return "type is required";
        }
        if (event.getTaskId() <= 0 || event.getProjectId() <= 0) {
            return "task_id and project_id must be positive";
        }
        return null;
    }

    private static String validate(SubscribeRequest request) {
        if (request.getProjectIdsList().stream().anyMatch(id -> id <= 0)) {
            return "project_ids must be positive";
        }
        if (request.hasAssigneeId() && request.getAssigneeId() <= 0) {
            return "assignee_id must be positive";
        }
        return null;
    }
}
