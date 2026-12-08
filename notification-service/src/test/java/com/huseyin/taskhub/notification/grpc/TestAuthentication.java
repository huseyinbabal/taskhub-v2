package com.huseyin.taskhub.notification.grpc;

import com.huseyin.taskhub.notification.membership.ProjectMembership;
import io.grpc.Context;
import io.grpc.Contexts;
import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import java.util.Set;

/** For tests about streaming rather than auth: every call runs as an authenticated user. */
final class TestAuthentication {

    /** Allows every requested project; no filter means projects 1 and 2. */
    static final ProjectMembership MEMBER_OF_ANY_REQUESTED =
            (token, requested) -> requested.isEmpty() ? Set.of(1L, 2L) : requested;

    private TestAuthentication() {}

    static ServerInterceptor asUser(long userId) {
        return new ServerInterceptor() {
            @Override
            public <Q, R> ServerCall.Listener<Q> interceptCall(
                    ServerCall<Q, R> call, Metadata headers, ServerCallHandler<Q, R> next) {
                Context context = Context.current()
                        .withValue(AuthenticatedSubscriber.CONTEXT_KEY, new AuthenticatedSubscriber(userId, "token"));
                return Contexts.interceptCall(context, call, headers, next);
            }
        };
    }
}
