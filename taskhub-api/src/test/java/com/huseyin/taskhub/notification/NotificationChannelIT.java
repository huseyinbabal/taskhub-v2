package com.huseyin.taskhub.notification;

import static org.awaitility.Awaitility.await;

import com.huseyin.taskhub.TestcontainersConfiguration;
import io.grpc.Attributes;
import io.grpc.Server;
import io.grpc.ServerTransportFilter;
import io.grpc.netty.NettyServerBuilder;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Connecting takes about as long as the publish deadline on a cold JVM. If the first event had to wait for it, that
 * event would be lost after every deploy.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class NotificationChannelIT {

    private static final AtomicInteger connections = new AtomicInteger();
    private static Server server;

    @DynamicPropertySource
    static void notificationService(DynamicPropertyRegistry registry) throws IOException {
        server = NettyServerBuilder.forAddress(new InetSocketAddress("localhost", 0))
                .addService(new FakeNotificationService())
                .addTransportFilter(new ServerTransportFilter() {
                    @Override
                    public Attributes transportReady(Attributes attributes) {
                        connections.incrementAndGet();
                        return attributes;
                    }
                })
                .build()
                .start();
        registry.add("spring.grpc.client.channel.notification.target", () -> "localhost:" + server.getPort());
    }

    @AfterAll
    static void stop() {
        server.shutdownNow();
    }

    @Test
    void connectsAtStartupBeforeTheFirstEvent() {
        await().atMost(Duration.ofSeconds(5)).until(() -> connections.get() == 1);
    }
}
