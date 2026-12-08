package com.huseyin.taskhub.notification.grpc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.huseyin.taskhub.notification.config.NotificationProperties;
import com.huseyin.taskhub.notification.subscription.SubscriberRegistry;
import com.huseyin.taskhub.proto.notification.v1.NotificationServiceGrpc;
import com.huseyin.taskhub.proto.notification.v1.NotificationServiceGrpc.NotificationServiceBlockingStub;
import com.huseyin.taskhub.proto.notification.v1.SubscribeRequest;
import com.huseyin.taskhub.proto.notification.v1.TaskEvent;
import com.huseyin.taskhub.proto.notification.v1.TaskEventType;
import io.grpc.ManagedChannel;
import io.grpc.Server;
import io.grpc.ServerInterceptors;
import io.grpc.Status;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import io.grpc.stub.ClientCallStreamObserver;
import io.grpc.stub.ClientResponseObserver;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * A subscriber that stops reading fills its bounded buffer and is evicted with RESOURCE_EXHAUSTED. The publisher and
 * the other subscribers carry on. The in-process transport reports a stream as not ready while the client has no
 * outstanding message requests, which is exactly a client that stopped reading.
 */
class SlowSubscriberTest {

    private static final int BUFFER = 4;

    private final SubscriberRegistry registry = new SubscriberRegistry();
    private final List<Subscriber> subscribers = new ArrayList<>();

    private Server server;
    private ManagedChannel channel;
    private NotificationServiceBlockingStub publisher;

    @BeforeEach
    void startServer() throws Exception {
        String name = InProcessServerBuilder.generateName();
        server = InProcessServerBuilder.forName(name)
                .addService(ServerInterceptors.intercept(
                        new NotificationGrpcService(
                                registry,
                                new NotificationProperties(BUFFER),
                                TestAuthentication.MEMBER_OF_ANY_REQUESTED),
                        TestAuthentication.asUser(1)))
                .build()
                .start();
        channel = InProcessChannelBuilder.forName(name).build();
        publisher = NotificationServiceGrpc.newBlockingStub(channel);
    }

    @AfterEach
    void stopServer() throws Exception {
        subscribers.forEach(Subscriber::cancel);
        channel.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
        server.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
    }

    @Test
    void slowSubscriberIsEvictedWhileOthersAndThePublisherAreUnaffected() {
        Subscriber fast = subscribe(true);
        Subscriber slow = subscribe(false);
        await().atMost(Duration.ofSeconds(1)).until(() -> registry.size() == 2);

        int total = BUFFER * 3;
        List<Integer> acks = new ArrayList<>();
        List<TaskEvent> published = new ArrayList<>();
        for (int i = 1; i <= total; i++) {
            TaskEvent event = event(i);
            published.add(event);
            acks.add(publisher
                    .withDeadlineAfter(1, TimeUnit.SECONDS)
                    .publishTaskEvent(event)
                    .getDeliveredCount());
        }

        // The slow stream holds BUFFER events; the next one overflows it.
        assertThat(acks.subList(0, BUFFER)).containsOnly(2);
        assertThat(acks.subList(BUFFER, total)).containsOnly(1);
        await().atMost(Duration.ofSeconds(1)).untilAsserted(() -> {
            assertThat(slow.status()).isEqualTo(Status.Code.RESOURCE_EXHAUSTED);
            assertThat(fast.events).containsExactlyElementsOf(published);
        });
        assertThat(slow.events).isEmpty();
        assertThat(registry.size()).isEqualTo(1);
    }

    @Test
    void subscriberThatResumesReadingGetsTheBufferedEventsInOrder() {
        Subscriber paused = subscribe(false);
        await().atMost(Duration.ofSeconds(1)).until(() -> registry.size() == 1);
        List<TaskEvent> published = new ArrayList<>();
        for (int i = 1; i <= BUFFER; i++) {
            published.add(event(i));
            publisher.publishTaskEvent(published.getLast());
        }

        paused.request(BUFFER);

        await().atMost(Duration.ofSeconds(1)).until(() -> paused.events.size() == BUFFER);
        assertThat(paused.events).containsExactlyElementsOf(published);
        assertThat(paused.status()).isNull();
    }

    private Subscriber subscribe(boolean reading) {
        Subscriber subscriber = new Subscriber(reading);
        subscribers.add(subscriber);
        NotificationServiceGrpc.newStub(channel)
                .subscribeTaskEvents(
                        SubscribeRequest.newBuilder().addProjectIds(1).build(), subscriber);
        return subscriber;
    }

    private static TaskEvent event(long taskId) {
        return TaskEvent.newBuilder()
                .setEventId(UUID.randomUUID().toString())
                .setType(TaskEventType.TASK_EVENT_TYPE_UPDATED)
                .setTaskId(taskId)
                .setProjectId(1)
                .build();
    }

    private static final class Subscriber implements ClientResponseObserver<SubscribeRequest, TaskEvent> {
        final List<TaskEvent> events = new CopyOnWriteArrayList<>();
        private final boolean reading;
        private volatile ClientCallStreamObserver<SubscribeRequest> call;
        private volatile Throwable error;

        Subscriber(boolean reading) {
            this.reading = reading;
        }

        @Override
        public void beforeStart(ClientCallStreamObserver<SubscribeRequest> call) {
            this.call = call;
            if (!reading) {
                call.disableAutoRequestWithInitial(0);
            }
        }

        void request(int count) {
            call.request(count);
        }

        void cancel() {
            call.cancel("test done", null);
        }

        Status.Code status() {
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
