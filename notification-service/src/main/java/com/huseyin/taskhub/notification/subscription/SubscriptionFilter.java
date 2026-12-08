package com.huseyin.taskhub.notification.subscription;

import com.huseyin.taskhub.proto.notification.v1.TaskEvent;
import java.util.Set;

/**
 * What a stream receives: events of the allowed projects (already narrowed to the subscriber's memberships, ADR 0003;
 * an empty set allows nothing), and, when an assignee is set, only that assignee's tasks.
 */
public record SubscriptionFilter(Set<Long> projectIds, Long assigneeId) {

    public SubscriptionFilter {
        projectIds = Set.copyOf(projectIds);
    }

    public boolean matches(TaskEvent event) {
        if (!projectIds.contains(event.getProjectId())) {
            return false;
        }
        return assigneeId == null || (event.hasAssigneeId() && event.getAssigneeId() == assigneeId);
    }
}
