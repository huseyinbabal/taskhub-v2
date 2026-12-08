package com.huseyin.taskhub.notification.grpc;

import static org.assertj.core.api.Assertions.assertThat;

import com.huseyin.taskhub.notification.config.NotificationProperties;
import com.huseyin.taskhub.notification.subscription.SubscriberRegistry;
import com.huseyin.taskhub.proto.notification.v1.NotificationServiceGrpc;
import com.huseyin.taskhub.proto.notification.v1.TaskEvent;
import com.huseyin.taskhub.proto.notification.v1.TaskEventType;
import io.grpc.ManagedChannel;
import io.grpc.Metadata;
import io.grpc.Server;
import io.grpc.ServerInterceptors;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import io.grpc.stub.MetadataUtils;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith(OutputCaptureExtension.class)
class CorrelationIdInterceptorTest {

    private static final Metadata.Key<String> CORRELATION_ID =
            Metadata.Key.of("x-correlation-id", Metadata.ASCII_STRING_MARSHALLER);

    private Server server;
    private ManagedChannel channel;

    @BeforeEach
    void startServer() throws Exception {
        String name = InProcessServerBuilder.generateName();
        NotificationGrpcService service = new NotificationGrpcService(
                new SubscriberRegistry(), new NotificationProperties(256), (token, requested) -> Set.of());
        server = InProcessServerBuilder.forName(name)
                .addService(ServerInterceptors.intercept(service, new CorrelationIdInterceptor()))
                .build()
                .start();
        channel = InProcessChannelBuilder.forName(name).build();
    }

    @AfterEach
    void stopServer() throws Exception {
        channel.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
        server.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
    }

    @Test
    void correlationIdFromClientMetadataIsLoggedAndEchoed(CapturedOutput output) {
        Metadata request = new Metadata();
        request.put(CORRELATION_ID, "corr-4711");

        Metadata response = publish(request);

        assertThat(output).contains("corr-4711").contains("PublishTaskEvent");
        assertThat(response.get(CORRELATION_ID)).isEqualTo("corr-4711");
    }

    @Test
    void missingCorrelationIdIsGenerated(CapturedOutput output) {
        Metadata response = publish(new Metadata());

        String generated = response.get(CORRELATION_ID);
        assertThat(UUID.fromString(generated)).isNotNull();
        assertThat(output).contains(generated);
    }

    @Test
    void unsafeCorrelationIdIsReplaced(CapturedOutput output) {
        Metadata request = new Metadata();
        request.put(CORRELATION_ID, "x".repeat(200));

        Metadata response = publish(request);

        assertThat(UUID.fromString(response.get(CORRELATION_ID))).isNotNull();
        assertThat(output).doesNotContain("x".repeat(200));
    }

    private Metadata publish(Metadata requestHeaders) {
        AtomicReference<Metadata> headers = new AtomicReference<>();
        AtomicReference<Metadata> trailers = new AtomicReference<>();
        NotificationServiceGrpc.newBlockingStub(channel)
                .withDeadlineAfter(5, TimeUnit.SECONDS)
                .withInterceptors(
                        MetadataUtils.newAttachHeadersInterceptor(requestHeaders),
                        MetadataUtils.newCaptureMetadataInterceptor(headers, trailers))
                .publishTaskEvent(TaskEvent.newBuilder()
                        .setEventId(UUID.randomUUID().toString())
                        .setType(TaskEventType.TASK_EVENT_TYPE_CREATED)
                        .setTaskId(1)
                        .setProjectId(1)
                        .build());
        return headers.get();
    }
}
