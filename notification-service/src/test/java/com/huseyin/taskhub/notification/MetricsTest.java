package com.huseyin.taskhub.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.huseyin.taskhub.notification.membership.ProjectMembership;
import com.huseyin.taskhub.proto.notification.v1.NotificationServiceGrpc;
import com.huseyin.taskhub.proto.notification.v1.SubscribeRequest;
import com.huseyin.taskhub.proto.notification.v1.TaskEvent;
import com.huseyin.taskhub.proto.notification.v1.TaskEventType;
import io.grpc.Context;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import io.grpc.Metadata;
import io.grpc.stub.MetadataUtils;
import io.grpc.stub.StreamObserver;
import java.time.Duration;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.grpc.test.autoconfigure.LocalGrpcServerPort;
import org.springframework.boot.micrometer.metrics.test.autoconfigure.AutoConfigureMetrics;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.test.web.servlet.MockMvc;

/** The metrics named in SPEC § Session 5, requirement 2, as Prometheus scrapes them. */
@SpringBootTest
@AutoConfigureMockMvc
@AutoConfigureMetrics
class MetricsTest {

    @LocalGrpcServerPort
    int port;

    @Autowired
    MockMvc mvc;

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
    void activeStreamsGaugeFollowsTheOpenStreams() {
        awaitActiveStreams(0);

        Context.CancellableContext first = subscribe();
        Context.CancellableContext second = subscribe();
        awaitActiveStreams(2);

        first.cancel(null);
        awaitActiveStreams(1);

        second.cancel(null);
        awaitActiveStreams(0);
    }

    @Test
    void grpcCallsHaveHistogramBucketsPerMethod() {
        NotificationServiceGrpc.newBlockingStub(channel)
                .withDeadlineAfter(5, TimeUnit.SECONDS)
                .publishTaskEvent(TaskEvent.newBuilder()
                        .setEventId(UUID.randomUUID().toString())
                        .setType(TaskEventType.TASK_EVENT_TYPE_CREATED)
                        .setProjectId(1)
                        .setTaskId(1)
                        .build());

        await().atMost(Duration.ofSeconds(5))
                .untilAsserted(() -> assertThat(scrape().lines())
                        .anyMatch(line ->
                                line.startsWith("grpc_server_seconds_bucket") && line.contains("PublishTaskEvent")));
    }

    private Context.CancellableContext subscribe() {
        Metadata headers = new Metadata();
        headers.put(
                Metadata.Key.of("authorization", Metadata.ASCII_STRING_MARSHALLER), "Bearer " + TestTokens.forUser(1));
        Context.CancellableContext stream = Context.current().withCancellation();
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
        return stream;
    }

    private void awaitActiveStreams(int expected) {
        await().atMost(Duration.ofSeconds(5))
                .untilAsserted(() -> assertThat(scrape().lines())
                        .contains("taskhub_notification_active_streams " + (double) expected));
    }

    private String scrape() throws Exception {
        return mvc.perform(get("/actuator/prometheus"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class FakeMembership {

        @Bean
        @Primary
        ProjectMembership everyoneIsAMemberOfProjectOne() {
            return (token, requested) -> Set.of(1L);
        }
    }
}
