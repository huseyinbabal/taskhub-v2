package com.huseyin.taskhub.notification.grpc;

import io.grpc.Context;

/** The verified caller of SubscribeTaskEvents, put into the gRPC context by {@link JwtAuthInterceptor}. */
record AuthenticatedSubscriber(long userId, String token) {

    static final Context.Key<AuthenticatedSubscriber> CONTEXT_KEY = Context.key("taskhub-subscriber");

    static AuthenticatedSubscriber current() {
        return CONTEXT_KEY.get();
    }

    @Override
    public String toString() {
        return "AuthenticatedSubscriber[userId=" + userId + ", token=****]";
    }
}
