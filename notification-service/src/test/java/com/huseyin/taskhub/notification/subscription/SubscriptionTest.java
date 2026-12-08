package com.huseyin.taskhub.notification.subscription;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.huseyin.taskhub.proto.notification.v1.SubscribeRequest;
import com.huseyin.taskhub.proto.notification.v1.TaskEvent;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.ServerCallStreamObserver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

class SubscriptionTest {

    private static final SubscriptionFilter ANY = SubscriptionFilter.from(SubscribeRequest.getDefaultInstance());

    private ServerCallStreamObserver<TaskEvent> stream;
    private Runnable onReady;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        stream = mock(ServerCallStreamObserver.class);
    }

    @Test
    void readyStreamGetsTheEventRightAway() {
        when(stream.isReady()).thenReturn(true);
        Subscription subscription = subscription(2);

        assertThat(subscription.offer(event(1))).isTrue();

        verify(stream).onNext(event(1));
    }

    @Test
    void notReadyStreamBuffersAndDrainsInOrderWhenReady() {
        Subscription subscription = subscription(2);
        assertThat(subscription.offer(event(1))).isTrue();
        assertThat(subscription.offer(event(2))).isTrue();
        verify(stream, never()).onNext(any());

        when(stream.isReady()).thenReturn(true);
        onReady.run();

        InOrder order = inOrder(stream);
        order.verify(stream).onNext(event(1));
        order.verify(stream).onNext(event(2));
    }

    @Test
    void overflowEndsTheStreamWithResourceExhaustedOnce() {
        Subscription subscription = subscription(2);
        subscription.offer(event(1));
        subscription.offer(event(2));

        assertThat(subscription.offer(event(3))).isFalse();
        assertThat(subscription.offer(event(4))).isFalse();

        ArgumentCaptor<Throwable> error = ArgumentCaptor.forClass(Throwable.class);
        verify(stream, times(1)).onError(error.capture());
        assertThat(Status.fromThrowable(error.getValue()).getCode()).isEqualTo(Status.Code.RESOURCE_EXHAUSTED);

        when(stream.isReady()).thenReturn(true);
        onReady.run();
        verify(stream, never()).onNext(any());
    }

    @Test
    void closeEndsTheStreamWithTheGivenStatusAndRejectsLaterEvents() {
        Subscription subscription = subscription(2);
        subscription.offer(event(1));

        subscription.close(Status.UNAVAILABLE);

        ArgumentCaptor<Throwable> error = ArgumentCaptor.forClass(Throwable.class);
        verify(stream).onError(error.capture());
        assertThat(error.getValue()).isInstanceOf(StatusRuntimeException.class);
        assertThat(Status.fromThrowable(error.getValue()).getCode()).isEqualTo(Status.Code.UNAVAILABLE);
        assertThat(subscription.offer(event(2))).isFalse();
    }

    @Test
    void cancelledStreamRejectsEvents() {
        when(stream.isCancelled()).thenReturn(true);

        assertThat(subscription(2).offer(event(1))).isFalse();
        verify(stream, never()).onNext(any());
    }

    private Subscription subscription(int capacity) {
        Subscription subscription = new Subscription(ANY, stream, capacity);
        ArgumentCaptor<Runnable> handler = ArgumentCaptor.forClass(Runnable.class);
        verify(stream).setOnReadyHandler(handler.capture());
        onReady = handler.getValue();
        return subscription;
    }

    private static TaskEvent event(long taskId) {
        return TaskEvent.newBuilder().setTaskId(taskId).setProjectId(1).build();
    }
}
