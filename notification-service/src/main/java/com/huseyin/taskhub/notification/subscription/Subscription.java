package com.huseyin.taskhub.notification.subscription;

import com.huseyin.taskhub.proto.notification.v1.TaskEvent;
import io.grpc.stub.ServerCallStreamObserver;

/** One open {@code SubscribeTaskEvents} stream and its filter. Identity-based: two streams are never equal. */
public final class Subscription {

    private final SubscriptionFilter filter;
    private final ServerCallStreamObserver<TaskEvent> stream;

    public Subscription(SubscriptionFilter filter, ServerCallStreamObserver<TaskEvent> stream) {
        this.filter = filter;
        this.stream = stream;
    }

    boolean matches(TaskEvent event) {
        return filter.matches(event);
    }

    /**
     * Sends one event. A gRPC stream observer is not thread-safe, so concurrent publishers are serialised per stream.
     *
     * @return false when the stream is gone (cancelled or failed) and should be dropped
     */
    synchronized boolean send(TaskEvent event) {
        if (stream.isCancelled()) {
            return false;
        }
        try {
            stream.onNext(event);
            return true;
        } catch (RuntimeException e) {
            // Typically CANCELLED: the client went away between the check and the send.
            return false;
        }
    }
}
