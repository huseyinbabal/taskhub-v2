package com.huseyin.taskhub.notification.grpc;

import io.grpc.ForwardingServerCall.SimpleForwardingServerCall;
import io.grpc.ForwardingServerCallListener.SimpleForwardingServerCallListener;
import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.grpc.Status;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.annotation.Order;
import org.springframework.grpc.server.GlobalServerInterceptor;
import org.springframework.stereotype.Component;

/**
 * Outermost of our interceptors: takes the {@code x-correlation-id} from the client (or makes one), echoes it in the
 * response headers, keeps it in the MDC while the call's callbacks run, and logs each call with its outcome. Runs
 * before authentication, so rejected calls are logged too.
 */
@Component
@GlobalServerInterceptor
@Order(CorrelationIdInterceptor.ORDER)
public class CorrelationIdInterceptor implements ServerInterceptor {

    /** After Boot's observation interceptor (order 0), which puts the traceId into the MDC. */
    static final int ORDER = 100;

    static final String MDC_KEY = "correlationId";
    static final Metadata.Key<String> HEADER = Metadata.Key.of("x-correlation-id", Metadata.ASCII_STRING_MARSHALLER);

    private static final Logger log = LoggerFactory.getLogger(CorrelationIdInterceptor.class);
    /** Client-supplied ids end up in logs: keep them short and free of control characters. */
    private static final Pattern SAFE = Pattern.compile("[A-Za-z0-9._:-]{1,64}");

    @Override
    public <Q, R> ServerCall.Listener<Q> interceptCall(
            ServerCall<Q, R> call, Metadata headers, ServerCallHandler<Q, R> next) {
        String supplied = headers.get(HEADER);
        String correlationId = supplied != null && SAFE.matcher(supplied).matches()
                ? supplied
                : UUID.randomUUID().toString();
        String method = call.getMethodDescriptor().getFullMethodName();

        ServerCall<Q, R> tracked = new SimpleForwardingServerCall<>(call) {
            @Override
            public void sendHeaders(Metadata responseHeaders) {
                responseHeaders.put(HEADER, correlationId);
                super.sendHeaders(responseHeaders);
            }

            @Override
            public void close(Status status, Metadata trailers) {
                trailers.put(HEADER, correlationId);
                runWithMdc(
                        correlationId,
                        () -> log.info(
                                "gRPC {} finished: {} [correlationId={}]", method, status.getCode(), correlationId));
                super.close(status, trailers);
            }
        };

        runWithMdc(correlationId, () -> log.info("gRPC {} started [correlationId={}]", method, correlationId));
        ServerCall.Listener<Q> listener = callWithMdc(correlationId, () -> next.startCall(tracked, headers));
        return new SimpleForwardingServerCallListener<>(listener) {
            @Override
            public void onMessage(Q message) {
                runWithMdc(correlationId, () -> super.onMessage(message));
            }

            @Override
            public void onHalfClose() {
                runWithMdc(correlationId, super::onHalfClose);
            }

            @Override
            public void onCancel() {
                runWithMdc(correlationId, super::onCancel);
            }

            @Override
            public void onComplete() {
                runWithMdc(correlationId, super::onComplete);
            }

            @Override
            public void onReady() {
                runWithMdc(correlationId, super::onReady);
            }
        };
    }

    private static void runWithMdc(String correlationId, Runnable action) {
        callWithMdc(correlationId, () -> {
            action.run();
            return null;
        });
    }

    private static <T> T callWithMdc(String correlationId, Supplier<T> action) {
        String previous = MDC.get(MDC_KEY);
        MDC.put(MDC_KEY, correlationId);
        try {
            return action.get();
        } finally {
            if (previous == null) {
                MDC.remove(MDC_KEY);
            } else {
                MDC.put(MDC_KEY, previous);
            }
        }
    }
}
