package com.huseyin.taskhub.config;

import com.huseyin.taskhub.proto.notification.v1.NotificationServiceGrpc;
import com.huseyin.taskhub.proto.notification.v1.NotificationServiceGrpc.NotificationServiceBlockingStub;
import io.grpc.ManagedChannel;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.grpc.client.GrpcChannelFactory;

/** The channel named "notification" is configured under {@code spring.grpc.client.channel.notification}. */
@Configuration(proxyBeanMethods = false)
class GrpcClientConfig {

    @Bean
    NotificationServiceBlockingStub notificationServiceStub(GrpcChannelFactory channels) {
        ManagedChannel channel = channels.createChannel("notification");
        // Connect now, in the background. By default the channel connects on the first call, and on a cold JVM that
        // takes longer than the publish deadline: the first events after a deploy would be lost.
        channel.getState(true);
        return NotificationServiceGrpc.newBlockingStub(channel);
    }
}
