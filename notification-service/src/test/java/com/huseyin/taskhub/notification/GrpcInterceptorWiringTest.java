package com.huseyin.taskhub.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.huseyin.taskhub.notification.membership.ProjectMembership;
import com.huseyin.taskhub.notification.subscription.SubscriberRegistry;
import com.huseyin.taskhub.proto.notification.v1.NotificationServiceGrpc;
import com.huseyin.taskhub.proto.notification.v1.SubscribeRequest;
import com.huseyin.taskhub.proto.notification.v1.TaskEvent;
import com.huseyin.taskhub.proto.notification.v1.TaskEventType;
import com.jayway.jsonpath.JsonPath;
import io.grpc.Context;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import io.grpc.Metadata;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.MetadataUtils;
import io.grpc.stub.StreamObserver;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.grpc.test.autoconfigure.LocalGrpcServerPort;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/** Both interceptors are registered globally on the real server, with the correlation id outermost. */
@SpringBootTest
@ExtendWith(OutputCaptureExtension.class)
class GrpcInterceptorWiringTest {

    private static final Metadata.Key<String> CORRELATION_ID =
            Metadata.Key.of("x-correlation-id", Metadata.ASCII_STRING_MARSHALLER);

    private static final Metadata.Key<String> AUTHORIZATION =
            Metadata.Key.of("authorization", Metadata.ASCII_STRING_MARSHALLER);

    @LocalGrpcServerPort
    int port;

    @Autowired
    SubscriberRegistry registry;

    private ManagedChannel channel;

    @BeforeEach
    void connect() {
        channel = ManagedChannelBuilder.forAddress("localhost", port)
                .usePlaintext()
                .build();
    }

    @AfterEach
    void disconnect() throws Exception {
        channel.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
    }

    @Test
    void rejectedSubscribeIsStillLoggedWithItsCorrelationId(CapturedOutput output) {
        Metadata headers = new Metadata();
        headers.put(CORRELATION_ID, "wiring-corr-1");

        assertThatThrownBy(() -> NotificationServiceGrpc.newBlockingStub(channel)
                        .withDeadlineAfter(5, TimeUnit.SECONDS)
                        .withInterceptors(MetadataUtils.newAttachHeadersInterceptor(headers))
                        .subscribeTaskEvents(SubscribeRequest.getDefaultInstance())
                        .hasNext())
                .isInstanceOfSatisfying(
                        StatusRuntimeException.class,
                        e -> assertThat(e.getStatus().getCode()).isEqualTo(Status.Code.UNAUTHENTICATED));
        assertThat(output).contains("wiring-corr-1").contains("UNAUTHENTICATED");
    }

    @Test
    void callIsLoggedAsJsonWithServiceTraceAndCorrelationId(CapturedOutput output) {
        Metadata headers = new Metadata();
        headers.put(CORRELATION_ID, "wiring-corr-2");

        NotificationServiceGrpc.newBlockingStub(channel)
                .withDeadlineAfter(5, TimeUnit.SECONDS)
                .withInterceptors(MetadataUtils.newAttachHeadersInterceptor(headers))
                .publishTaskEvent(TaskEvent.newBuilder()
                        .setEventId(UUID.randomUUID().toString())
                        .setType(TaskEventType.TASK_EVENT_TYPE_CREATED)
                        .setProjectId(1)
                        .setTaskId(1)
                        .build());

        await().atMost(Duration.ofSeconds(5))
                .untilAsserted(() -> assertThat(
                                output.getOut().lines().map(line -> JsonPath.<Map<String, Object>>read(line, "$")))
                        .filteredOn(line -> "wiring-corr-2".equals(line.get("correlationId")))
                        .hasSize(2) // started and finished
                        .allSatisfy(line -> {
                            assertThat((String) line.get("traceId")).matches("[0-9a-f]{32}");
                            assertThat((String) line.get("spanId")).matches("[0-9a-f]{16}");
                            assertThat(JsonPath.<String>read(line, "$.service.name"))
                                    .isEqualTo("notification-service");
                        }));
    }

    @Test
    void validTokenOpensTheStream() {
        Metadata headers = new Metadata();
        headers.put(AUTHORIZATION, "Bearer " + TestTokens.forUser(1));
        Context.CancellableContext stream = Context.current().withCancellation();
        try {
            stream.run(() -> NotificationServiceGrpc.newStub(channel)
                    .withInterceptors(MetadataUtils.newAttachHeadersInterceptor(headers))
                    .subscribeTaskEvents(SubscribeRequest.getDefaultInstance(), new StreamObserver<>() {
                        @Override
                        public void onNext(TaskEvent event) {}

                        @Override
                        public void onError(Throwable t) {}

                        @Override
                        public void onCompleted() {}
                    }));

            await().atMost(Duration.ofSeconds(2)).until(() -> registry.size() == 1);
        } finally {
            stream.cancel(null);
        }
    }

    @Test
    void publishWorksWithoutAToken() {
        int delivered = NotificationServiceGrpc.newBlockingStub(channel)
                .withDeadlineAfter(5, TimeUnit.SECONDS)
                .publishTaskEvent(TaskEvent.newBuilder()
                        .setEventId(UUID.randomUUID().toString())
                        .setType(TaskEventType.TASK_EVENT_TYPE_CREATED)
                        .setTaskId(1)
                        .setProjectId(1)
                        .build())
                .getDeliveredCount();

        assertThat(delivered).isZero();
    }

    /** task-api isn't running in this test. */
    @TestConfiguration(proxyBeanMethods = false)
    static class AnyProjectMembership {
        @Bean
        @Primary
        ProjectMembership anyProjectMembership() {
            return (token, requested) -> requested.isEmpty() ? Set.of(1L) : requested;
        }
    }
}
