package com.huseyin.taskhub.notification.grpc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.huseyin.taskhub.notification.config.NotificationProperties;
import com.huseyin.taskhub.notification.subscription.SubscriberRegistry;
import com.huseyin.taskhub.proto.notification.v1.NotificationServiceGrpc;
import com.huseyin.taskhub.proto.notification.v1.NotificationServiceGrpc.NotificationServiceBlockingStub;
import com.huseyin.taskhub.proto.notification.v1.NotificationServiceGrpc.NotificationServiceStub;
import com.huseyin.taskhub.proto.notification.v1.PublishAck;
import com.huseyin.taskhub.proto.notification.v1.SubscribeRequest;
import com.huseyin.taskhub.proto.notification.v1.TaskEvent;
import com.huseyin.taskhub.proto.notification.v1.TaskEventType;
import com.huseyin.taskhub.proto.notification.v1.TaskStatus;
import io.grpc.Context;
import io.grpc.ManagedChannel;
import io.grpc.Server;
import io.grpc.ServerInterceptors;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import io.grpc.stub.StreamObserver;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Publish and subscribe over a real (in-process) gRPC channel. */
class NotificationGrpcServiceTest {

    private final SubscriberRegistry registry = new SubscriberRegistry();
    private final List<Context.CancellableContext> openStreams = new CopyOnWriteArrayList<>();

    private Server server;
    private ManagedChannel channel;
    private NotificationServiceBlockingStub blocking;
    private NotificationServiceStub async;

    @BeforeEach
    void startServer() throws Exception {
        String name = InProcessServerBuilder.generateName();
        server = InProcessServerBuilder.forName(name)
                .addService(ServerInterceptors.intercept(
                        new NotificationGrpcService(
                                registry, new NotificationProperties(256), TestAuthentication.MEMBER_OF_ANY_REQUESTED),
                        TestAuthentication.asUser(1)))
                .build()
                .start();
        channel = InProcessChannelBuilder.forName(name).build();
        blocking = NotificationServiceGrpc.newBlockingStub(channel).withDeadlineAfter(5, TimeUnit.SECONDS);
        async = NotificationServiceGrpc.newStub(channel);
    }

    @AfterEach
    void stopServer() throws Exception {
        openStreams.forEach(stream -> stream.cancel(null));
        channel.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
        server.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
    }

    @Test
    void publishedEventReachesOnlyMatchingSubscribers() {
        Received project1 =
                subscribe(SubscribeRequest.newBuilder().addProjectIds(1).build());
        Received project2 =
                subscribe(SubscribeRequest.newBuilder().addProjectIds(2).build());
        Received assignee7 =
                subscribe(SubscribeRequest.newBuilder().setAssigneeId(7).build());
        Received project1AndAssignee8 = subscribe(
                SubscribeRequest.newBuilder().addProjectIds(1).setAssigneeId(8).build());
        Received everything = subscribe(SubscribeRequest.getDefaultInstance());
        awaitSubscribers(5);

        TaskEvent event = event(1, 7);
        blocking.publishTaskEvent(event);

        await().atMost(Duration.ofSeconds(1)).untilAsserted(() -> {
            assertThat(project1.events).containsExactly(event);
            assertThat(assignee7.events).containsExactly(event);
            assertThat(everything.events).containsExactly(event);
        });
        assertThat(project2.events).isEmpty();
        assertThat(project1AndAssignee8.events).isEmpty();
    }

    @Test
    void ackCountsTheMatchingStreams() {
        subscribe(SubscribeRequest.newBuilder().addProjectIds(1).build());
        subscribe(
                SubscribeRequest.newBuilder().addAllProjectIds(List.of(1L, 2L)).build());
        subscribe(SubscribeRequest.newBuilder().addProjectIds(2).build());
        awaitSubscribers(3);

        TaskEvent event = event(1, 0);
        PublishAck ack = blocking.publishTaskEvent(event);

        assertThat(ack.getDeliveredCount()).isEqualTo(2);
        assertThat(ack.getEventId()).isEqualTo(event.getEventId());
    }

    @Test
    void publishWithoutSubscribersIsAcknowledgedWithZero() {
        assertThat(blocking.publishTaskEvent(event(1, 0)).getDeliveredCount()).isZero();
    }

    @Test
    void unassignedTaskDoesNotMatchAnAssigneeFilter() {
        Received assignee7 =
                subscribe(SubscribeRequest.newBuilder().setAssigneeId(7).build());
        awaitSubscribers(1);

        PublishAck ack = blocking.publishTaskEvent(event(1, 0));

        assertThat(ack.getDeliveredCount()).isZero();
        assertThat(assignee7.events).isEmpty();
    }

    @Test
    void cancellingTheStreamRemovesTheSubscription() {
        Received kept = subscribe(SubscribeRequest.newBuilder().addProjectIds(1).build());
        Received cancelled =
                subscribe(SubscribeRequest.newBuilder().addProjectIds(1).build());
        awaitSubscribers(2);

        cancelled.cancel();

        await().atMost(Duration.ofSeconds(1)).until(() -> registry.size() == 1);
        assertThat(blocking.publishTaskEvent(event(1, 0)).getDeliveredCount()).isEqualTo(1);
        await().atMost(Duration.ofSeconds(1)).until(() -> kept.events.size() == 1);
    }

    @Test
    void publishRejectsAnIncompleteEvent() {
        TaskEvent noType = event(1, 0).toBuilder()
                .setType(TaskEventType.TASK_EVENT_TYPE_UNSPECIFIED)
                .build();
        TaskEvent noProject = event(1, 0).toBuilder().setProjectId(0).build();
        TaskEvent noEventId = event(1, 0).toBuilder().clearEventId().build();

        for (TaskEvent invalid : List.of(noType, noProject, noEventId)) {
            assertThatThrownBy(() -> blocking.publishTaskEvent(invalid))
                    .isInstanceOfSatisfying(
                            StatusRuntimeException.class,
                            e -> assertThat(e.getStatus().getCode()).isEqualTo(Status.Code.INVALID_ARGUMENT));
        }
    }

    @Test
    void subscribeRejectsNonPositiveIds() {
        Received badProject =
                subscribe(SubscribeRequest.newBuilder().addProjectIds(0).build());
        Received badAssignee =
                subscribe(SubscribeRequest.newBuilder().setAssigneeId(-1).build());

        await().atMost(Duration.ofSeconds(1)).untilAsserted(() -> {
            assertThat(badProject.error()).isEqualTo(Status.Code.INVALID_ARGUMENT);
            assertThat(badAssignee.error()).isEqualTo(Status.Code.INVALID_ARGUMENT);
        });
        assertThat(registry.size()).isZero();
    }

    private void awaitSubscribers(int count) {
        await().atMost(Duration.ofSeconds(1)).until(() -> registry.size() == count);
    }

    private Received subscribe(SubscribeRequest request) {
        Received received = new Received(Context.current().withCancellation());
        openStreams.add(received.context);
        received.context.run(() -> async.subscribeTaskEvents(request, received));
        return received;
    }

    private static TaskEvent event(long projectId, long assigneeId) {
        TaskEvent.Builder event = TaskEvent.newBuilder()
                .setEventId(UUID.randomUUID().toString())
                .setType(TaskEventType.TASK_EVENT_TYPE_CREATED)
                .setTaskId(42)
                .setProjectId(projectId)
                .setTitle("Write the docs")
                .setStatus(TaskStatus.TASK_STATUS_TODO)
                .setActorId(1);
        if (assigneeId > 0) {
            event.setAssigneeId(assigneeId);
        }
        return event.build();
    }

    private static final class Received implements StreamObserver<TaskEvent> {
        final List<TaskEvent> events = new CopyOnWriteArrayList<>();
        final Context.CancellableContext context;
        private volatile Throwable error;

        Received(Context.CancellableContext context) {
            this.context = context;
        }

        void cancel() {
            context.cancel(null);
        }

        Status.Code error() {
            return error == null ? null : Status.fromThrowable(error).getCode();
        }

        @Override
        public void onNext(TaskEvent event) {
            events.add(event);
        }

        @Override
        public void onError(Throwable t) {
            error = t;
        }

        @Override
        public void onCompleted() {}
    }
}
