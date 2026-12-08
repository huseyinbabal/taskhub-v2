package com.huseyin.taskhub.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.huseyin.taskhub.notification.membership.ProjectMembership;
import com.huseyin.taskhub.notification.subscription.SubscriberRegistry;
import com.huseyin.taskhub.proto.notification.v1.NotificationServiceGrpc;
import com.huseyin.taskhub.proto.notification.v1.SubscribeRequest;
import com.huseyin.taskhub.proto.notification.v1.TaskEvent;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import io.grpc.Metadata;
import io.grpc.Status;
import io.grpc.stub.MetadataUtils;
import io.grpc.stub.StreamObserver;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

/**
 * Stopping the real application ends open subscriber streams with UNAVAILABLE right away, so clients reconnect and the
 * gRPC server doesn't sit out its grace period waiting for streams that never end on their own.
 */
class GracefulShutdownTest {

    @Test
    void shutdownEndsOpenStreamsWithUnavailable() throws Exception {
        ConfigurableApplicationContext app = new SpringApplicationBuilder(
                        NotificationServiceApplication.class, AnyProjectMembership.class)
                .run("--server.port=0", "--spring.grpc.server.port=0");
        int port = app.getEnvironment().getRequiredProperty("local.grpc.server.port", Integer.class);
        SubscriberRegistry registry = app.getBean(SubscriberRegistry.class);
        ManagedChannel channel = ManagedChannelBuilder.forAddress("localhost", port)
                .usePlaintext()
                .build();
        AtomicReference<Throwable> error = new AtomicReference<>();
        try {
            Metadata headers = new Metadata();
            headers.put(
                    Metadata.Key.of("authorization", Metadata.ASCII_STRING_MARSHALLER),
                    "Bearer " + TestTokens.forUser(1));
            NotificationServiceGrpc.newStub(channel)
                    .withInterceptors(MetadataUtils.newAttachHeadersInterceptor(headers))
                    .subscribeTaskEvents(SubscribeRequest.getDefaultInstance(), new StreamObserver<TaskEvent>() {
                        @Override
                        public void onNext(TaskEvent event) {}

                        @Override
                        public void onError(Throwable t) {
                            error.set(t);
                        }

                        @Override
                        public void onCompleted() {}
                    });
            await().atMost(Duration.ofSeconds(2)).until(() -> registry.size() == 1);

            long started = System.nanoTime();
            app.close();
            Duration closeTook = Duration.ofNanos(System.nanoTime() - started);

            await().atMost(Duration.ofSeconds(5))
                    .untilAsserted(() -> assertThat(error.get()).isNotNull());
            Status status = Status.fromThrowable(error.get());
            assertThat(status.getCode()).isEqualTo(Status.Code.UNAVAILABLE);
            assertThat(status.getDescription()).contains("shutting down");
            // Without our hook the gRPC server waits out its grace period (30 s) for the open stream first.
            assertThat(closeTook).isLessThan(Duration.ofSeconds(10));
        } finally {
            app.close();
            channel.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
        }
    }

    /** task-api isn't running here; the user may see any project. */
    @Configuration(proxyBeanMethods = false)
    static class AnyProjectMembership {
        @Bean
        @Primary
        ProjectMembership anyProjectMembership() {
            return (token, requested) -> requested.isEmpty() ? Set.of(1L) : requested;
        }
    }
}
