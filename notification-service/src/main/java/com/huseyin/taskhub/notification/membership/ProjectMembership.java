package com.huseyin.taskhub.notification.membership;

import java.util.Set;

/** Which projects a subscriber may receive events for (ADR 0003). */
@FunctionalInterface
public interface ProjectMembership {

    /**
     * @param bearerToken the subscriber's own token, already verified
     * @param requested project ids from the subscribe request; empty means "all of mine"
     * @return the projects to stream: {@code requested} if the user may see every one of them, otherwise all the user's
     *     projects when {@code requested} is empty
     * @throws io.grpc.StatusRuntimeException PERMISSION_DENIED, NOT_FOUND, UNAUTHENTICATED or UNAVAILABLE
     */
    Set<Long> allowedProjects(String bearerToken, Set<Long> requested);
}
