package com.huseyin.taskhub.notification;

import com.huseyin.taskhub.proto.notification.v1.NotificationServiceGrpc;
import com.huseyin.taskhub.proto.notification.v1.PublishAck;
import com.huseyin.taskhub.proto.notification.v1.TaskEvent;
import io.grpc.Context;
import io.grpc.Deadline;
import io.grpc.Server;
import io.grpc.Status;
import io.grpc.netty.NettyServerBuilder;
import io.grpc.stub.StreamObserver;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

/**
 * Stands in for notification-service in taskhub-api tests. It records every published event and the deadline the call
 * arrived with, and can be told to fail or to never answer.
 */
public class FakeNotificationService extends NotificationServiceGrpc.NotificationServiceImplBase {

    public final List<TaskEvent> received = new CopyOnWriteArrayList<>();
    /** Milliseconds left on each call's deadline when it arrived; -1 when the call had no deadline. */
    public final List<Long> deadlinesMillis = new CopyOnWriteArrayList<>();

    private volatile Status failWith;
    private volatile boolean hang;

    /** Starts a real (Netty) server on a free localhost port; see {@link Server#getPort()}. */
    public static Server start(FakeNotificationService service) {
        try {
            return NettyServerBuilder.forAddress(new InetSocketAddress("localhost", 0))
                    .addService(service)
                    .build()
                    .start();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public void reset() {
        received.clear();
        deadlinesMillis.clear();
        failWith = null;
        hang = false;
    }

    public void failWith(Status status) {
        this.failWith = status;
    }

    /** Never answers, like a stuck server: only the caller's deadline ends the call. */
    public void hang() {
        this.hang = true;
    }

    @Override
    public void publishTaskEvent(TaskEvent event, StreamObserver<PublishAck> response) {
        Deadline deadline = Context.current().getDeadline();
        deadlinesMillis.add(deadline == null ? -1 : deadline.timeRemaining(TimeUnit.MILLISECONDS));
        received.add(event);
        if (hang) {
            return;
        }
        if (failWith != null) {
            response.onError(failWith.asRuntimeException());
            return;
        }
        response.onNext(PublishAck.newBuilder()
                .setEventId(event.getEventId())
                .setDeliveredCount(1)
                .build());
        response.onCompleted();
    }
}
