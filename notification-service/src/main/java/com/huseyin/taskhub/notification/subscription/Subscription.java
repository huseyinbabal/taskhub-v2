package com.huseyin.taskhub.notification.subscription;

import com.huseyin.taskhub.proto.notification.v1.TaskEvent;
import io.grpc.Status;
import io.grpc.stub.ServerCallStreamObserver;
import java.util.Queue;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * One open {@code SubscribeTaskEvents} stream, its filter and a bounded buffer.
 *
 * <p>Events are only written while gRPC flow control says the stream {@linkplain ServerCallStreamObserver#isReady()
 * is ready}; otherwise they wait in the buffer and the on-ready handler drains them. A client that stops reading
 * fills the buffer, and the next event ends its stream with {@code RESOURCE_EXHAUSTED}. {@link #offer} never blocks.
 *
 * <p>All writes to the stream ({@code onNext}, {@code onError}) happen inside {@link #drain()}, which runs on one
 * thread at a time, because a gRPC stream observer is not thread-safe.
 */
public final class Subscription {

    private final SubscriptionFilter filter;
    private final ServerCallStreamObserver<TaskEvent> stream;
    private final Queue<TaskEvent> buffer;
    private final AtomicInteger drainRequests = new AtomicInteger();
    private final AtomicReference<Status> closing = new AtomicReference<>();
    private volatile boolean closed;

    public Subscription(SubscriptionFilter filter, ServerCallStreamObserver<TaskEvent> stream, int capacity) {
        this.filter = filter;
        this.stream = stream;
        this.buffer = new ArrayBlockingQueue<>(capacity);
        stream.setOnReadyHandler(this::drain);
    }

    boolean matches(TaskEvent event) {
        return filter.matches(event);
    }

    /**
     * Queues the event and writes as much as the stream accepts.
     *
     * @return false when the stream is gone (cancelled, failed, closed or just overflowed) and should be dropped
     */
    boolean offer(TaskEvent event) {
        if (isGone()) {
            return false;
        }
        if (!buffer.offer(event)) {
            closing.compareAndSet(
                    null,
                    Status.RESOURCE_EXHAUSTED.withDescription(
                            "subscriber too slow: more than %d events buffered".formatted(capacity())));
        }
        drain();
        return !isGone();
    }

    /** Ends the stream with the given status (e.g. UNAVAILABLE on shutdown). Buffered events are dropped. */
    void close(Status status) {
        closing.compareAndSet(null, status);
        drain();
    }

    private boolean isGone() {
        return closed || closing.get() != null || stream.isCancelled();
    }

    private int capacity() {
        return buffer.size() + ((ArrayBlockingQueue<TaskEvent>) buffer).remainingCapacity();
    }

    /** Work-in-progress loop: whoever turns the counter from 0 drains; everyone else just asks for another pass. */
    private void drain() {
        if (drainRequests.getAndIncrement() != 0) {
            return;
        }
        int missed = 1;
        do {
            drainOnce();
            missed = drainRequests.addAndGet(-missed);
        } while (missed != 0);
    }

    private void drainOnce() {
        if (closed) {
            buffer.clear();
            return;
        }
        Status status = closing.get();
        if (status != null) {
            closed = true;
            buffer.clear();
            try {
                stream.onError(status.asRuntimeException());
            } catch (RuntimeException alreadyClosed) {
                // The client went away first; nothing left to tell it.
            }
            return;
        }
        try {
            while (stream.isReady() && !stream.isCancelled()) {
                TaskEvent next = buffer.poll();
                if (next == null) {
                    return;
                }
                stream.onNext(next);
            }
        } catch (RuntimeException e) {
            // Typically CANCELLED: the client went away while we were writing.
            closed = true;
            buffer.clear();
        }
    }
}
