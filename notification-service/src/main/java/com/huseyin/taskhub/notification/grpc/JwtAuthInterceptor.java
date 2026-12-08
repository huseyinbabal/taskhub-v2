package com.huseyin.taskhub.notification.grpc;

import com.huseyin.taskhub.proto.notification.v1.NotificationServiceGrpc;
import io.grpc.Context;
import io.grpc.Contexts;
import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.grpc.Status;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.Order;
import org.springframework.grpc.server.GlobalServerInterceptor;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.stereotype.Component;

/**
 * Authenticates {@code SubscribeTaskEvents} only: a user token in the {@code authorization} metadata, signed with the
 * key taskhub-api uses. {@code PublishTaskEvent} is left alone, since Istio mTLS identifies its caller (SPEC § Session
 * 3). Health and reflection stay open.
 */
@Component
@GlobalServerInterceptor
@Order(CorrelationIdInterceptor.ORDER + 1)
public class JwtAuthInterceptor implements ServerInterceptor {

    private static final Logger log = LoggerFactory.getLogger(JwtAuthInterceptor.class);
    private static final Metadata.Key<String> AUTHORIZATION =
            Metadata.Key.of("authorization", Metadata.ASCII_STRING_MARSHALLER);
    private static final String BEARER = "bearer ";
    private static final String SUBSCRIBE =
            NotificationServiceGrpc.getSubscribeTaskEventsMethod().getFullMethodName();

    private final JwtDecoder decoder;

    public JwtAuthInterceptor(JwtDecoder decoder) {
        this.decoder = decoder;
    }

    @Override
    public <Q, R> ServerCall.Listener<Q> interceptCall(
            ServerCall<Q, R> call, Metadata headers, ServerCallHandler<Q, R> next) {
        if (!SUBSCRIBE.equals(call.getMethodDescriptor().getFullMethodName())) {
            return next.startCall(call, headers);
        }
        AuthenticatedSubscriber subscriber = authenticate(headers.get(AUTHORIZATION));
        if (subscriber == null) {
            call.close(Status.UNAUTHENTICATED.withDescription("a valid bearer token is required"), new Metadata());
            return new ServerCall.Listener<>() {};
        }
        Context context = Context.current().withValue(AuthenticatedSubscriber.CONTEXT_KEY, subscriber);
        return Contexts.interceptCall(context, call, headers, next);
    }

    private AuthenticatedSubscriber authenticate(String authorization) {
        if (authorization == null || !authorization.toLowerCase(Locale.ROOT).startsWith(BEARER)) {
            return null;
        }
        String token = authorization.substring(BEARER.length()).trim();
        if (token.isEmpty()) {
            return null;
        }
        try {
            Jwt jwt = decoder.decode(token);
            return new AuthenticatedSubscriber(Long.parseLong(jwt.getSubject()), token);
        } catch (JwtException | NumberFormatException e) {
            log.debug("Rejected subscriber token: {}", e.getMessage());
            return null;
        }
    }
}
