package com.huseyin.taskhub.notification;

import com.huseyin.taskhub.proto.notification.v1.NotificationServiceGrpc;
import org.springframework.grpc.server.service.GrpcService;

/**
 * Registers NotificationService with the gRPC server. Both RPCs still answer {@code UNIMPLEMENTED}; publish and
 * subscribe arrive in T16.
 */
@GrpcService
class NotificationGrpcService extends NotificationServiceGrpc.NotificationServiceImplBase {}
