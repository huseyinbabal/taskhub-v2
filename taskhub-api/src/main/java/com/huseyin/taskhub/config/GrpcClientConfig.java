package com.huseyin.taskhub.config;

import com.huseyin.taskhub.proto.notification.v1.NotificationServiceGrpc;
import com.huseyin.taskhub.proto.notification.v1.NotificationServiceGrpc.NotificationServiceBlockingStub;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.grpc.client.GrpcChannelFactory;

/** The channel named "notification" is configured under {@code spring.grpc.client.channel.notification}. */
@Configuration(proxyBeanMethods = false)
class GrpcClientConfig {

    @Bean
    NotificationServiceBlockingStub notificationServiceStub(GrpcChannelFactory channels) {
        return NotificationServiceGrpc.newBlockingStub(channels.createChannel("notification"));
    }
}
