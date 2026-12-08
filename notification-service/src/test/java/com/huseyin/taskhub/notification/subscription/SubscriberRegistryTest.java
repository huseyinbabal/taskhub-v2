package com.huseyin.taskhub.notification.subscription;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.huseyin.taskhub.proto.notification.v1.SubscribeRequest;
import com.huseyin.taskhub.proto.notification.v1.TaskEvent;
import io.grpc.Status;
import io.grpc.stub.ServerCallStreamObserver;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class SubscriberRegistryTest {

    private static final TaskEvent EVENT =
            TaskEvent.newBuilder().setProjectId(1).build();

    private final SubscriberRegistry registry = new SubscriberRegistry();

    @Test
    void addAndRemoveChangeTheSize() {
        Subscription first = subscription(observer());
        Subscription second = subscription(observer());

        registry.add(first);
        registry.add(second);
        assertThat(registry.size()).isEqualTo(2);

        registry.remove(first);
        assertThat(registry.size()).isEqualTo(1);
    }

    @Test
    void cancelledStreamIsSkippedAndRemoved() {
        ServerCallStreamObserver<TaskEvent> cancelled = observer();
        when(cancelled.isCancelled()).thenReturn(true);
        registry.add(subscription(cancelled));

        assertThat(registry.publish(EVENT)).isZero();
        verify(cancelled, never()).onNext(any());
        assertThat(registry.size()).isZero();
    }

    @Test
    void streamThatFailsOnSendIsRemovedWithoutAffectingTheOthers() {
        ServerCallStreamObserver<TaskEvent> broken = observer();
        doThrow(Status.CANCELLED.asRuntimeException()).when(broken).onNext(any());
        ServerCallStreamObserver<TaskEvent> healthy = observer();
        registry.add(subscription(broken));
        registry.add(subscription(healthy));

        assertThat(registry.publish(EVENT)).isEqualTo(1);
        verify(healthy).onNext(EVENT);
        assertThat(registry.size()).isEqualTo(1);
    }

    @Test
    void closeAllEndsEveryStreamWithUnavailableAndEmptiesTheRegistry() {
        ServerCallStreamObserver<TaskEvent> first = observer();
        ServerCallStreamObserver<TaskEvent> second = observer();
        registry.add(subscription(first));
        registry.add(subscription(second));

        registry.closeAll(Status.UNAVAILABLE);

        for (ServerCallStreamObserver<TaskEvent> stream : List.of(first, second)) {
            verify(stream).onError(argThat(t -> Status.fromThrowable(t).getCode() == Status.Code.UNAVAILABLE));
        }
        assertThat(registry.size()).isZero();
    }

    /** StreamObserver is not thread-safe: concurrent publishers must never call onNext on one stream at once. */
    @Test
    void concurrentPublishersNeverOverlapOnOneStream() throws Exception {
        AtomicInteger inFlight = new AtomicInteger();
        AtomicBoolean overlapped = new AtomicBoolean();
        AtomicInteger delivered = new AtomicInteger();
        ServerCallStreamObserver<TaskEvent> observer = observer();
        doAnswer(invocation -> {
                    if (inFlight.incrementAndGet() > 1) {
                        overlapped.set(true);
                    }
                    for (int i = 0; i < 1_000; i++) {
                        Thread.onSpinWait();
                    }
                    inFlight.decrementAndGet();
                    delivered.incrementAndGet();
                    return null;
                })
                .when(observer)
                .onNext(any());
        registry.add(subscription(observer));

        int publishers = 8;
        int perPublisher = 200;
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> results = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(publishers)) {
            for (int p = 0; p < publishers; p++) {
                results.add(pool.submit(() -> {
                    start.await();
                    for (int i = 0; i < perPublisher; i++) {
                        registry.publish(EVENT);
                    }
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> result : results) {
                result.get(10, TimeUnit.SECONDS);
            }
        }

        assertThat(overlapped).isFalse();
        assertThat(delivered).hasValue(publishers * perPublisher);
    }

    private static Subscription subscription(ServerCallStreamObserver<TaskEvent> observer) {
        return new Subscription(SubscriptionFilter.from(SubscribeRequest.getDefaultInstance()), observer, 10_000);
    }

    @SuppressWarnings("unchecked")
    private static ServerCallStreamObserver<TaskEvent> observer() {
        ServerCallStreamObserver<TaskEvent> observer = mock(ServerCallStreamObserver.class);
        when(observer.isReady()).thenReturn(true);
        return observer;
    }
}
