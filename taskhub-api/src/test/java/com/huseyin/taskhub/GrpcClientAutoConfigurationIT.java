package com.huseyin.taskhub;

import static org.assertj.core.api.Assertions.assertThat;

import io.grpc.Server;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.grpc.client.GrpcChannelFactory;

/** taskhub-api starts with the Spring gRPC client auto-configuration on, and is not a gRPC server itself. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class GrpcClientAutoConfigurationIT {

    @Autowired
    ApplicationContext context;

    @Test
    void channelFactoryIsAutoConfigured() {
        assertThat(context.getBeanProvider(GrpcChannelFactory.class).getIfAvailable())
                .isNotNull();
    }

    @Test
    void doesNotStartAGrpcServer() {
        assertThat(context.getBeanNamesForType(Server.class)).isEmpty();
    }
}
