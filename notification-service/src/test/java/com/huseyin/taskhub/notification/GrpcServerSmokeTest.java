package com.huseyin.taskhub.notification;

import static org.assertj.core.api.Assertions.assertThat;

import com.huseyin.taskhub.proto.notification.v1.NotificationServiceGrpc;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import io.grpc.health.v1.HealthCheckRequest;
import io.grpc.health.v1.HealthCheckResponse.ServingStatus;
import io.grpc.health.v1.HealthGrpc;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.grpc.test.autoconfigure.LocalGrpcServerPort;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.grpc.server.service.GrpcServiceDiscoverer;

/**
 * The Spring gRPC server auto-configuration starts a real network server next to the web server and registers
 * NotificationService. Spring gRPC only starts the server when at least one service bean exists.
 */
@SpringBootTest
class GrpcServerSmokeTest {

    @LocalGrpcServerPort
    int grpcPort;

    @Autowired
    GrpcServiceDiscoverer services;

    @Test
    void grpcServerAnswersTheStandardHealthCheck() throws Exception {
        assertThat(healthOf("")).isEqualTo(ServingStatus.SERVING);
    }

    @Test
    void notificationServiceIsRegistered() {
        assertThat(services.listServiceNames()).contains(NotificationServiceGrpc.SERVICE_NAME);
    }

    private ServingStatus healthOf(String service) throws InterruptedException {
        ManagedChannel channel = ManagedChannelBuilder.forAddress("localhost", grpcPort)
                .usePlaintext()
                .build();
        try {
            return HealthGrpc.newBlockingStub(channel)
                    .withDeadlineAfter(5, TimeUnit.SECONDS)
                    .check(HealthCheckRequest.newBuilder().setService(service).build())
                    .getStatus();
        } finally {
            channel.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
        }
    }
}
