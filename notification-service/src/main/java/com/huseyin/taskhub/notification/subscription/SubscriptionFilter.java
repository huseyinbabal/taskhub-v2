package com.huseyin.taskhub.notification.subscription;

import com.huseyin.taskhub.proto.notification.v1.SubscribeRequest;
import com.huseyin.taskhub.proto.notification.v1.TaskEvent;
import java.util.Set;

/**
 * What a subscriber asked for. Project ids and assignee are combined with AND. No project ids means any project; no
 * assignee means any assignee, including unassigned tasks.
 */
public record SubscriptionFilter(Set<Long> projectIds, Long assigneeId) {

    public SubscriptionFilter {
        projectIds = Set.copyOf(projectIds);
    }

    public static SubscriptionFilter from(SubscribeRequest request) {
        return new SubscriptionFilter(
                Set.copyOf(request.getProjectIdsList()), request.hasAssigneeId() ? request.getAssigneeId() : null);
    }

    public boolean matches(TaskEvent event) {
        if (!projectIds.isEmpty() && !projectIds.contains(event.getProjectId())) {
            return false;
        }
        return assigneeId == null || (event.hasAssigneeId() && event.getAssigneeId() == assigneeId);
    }
}
