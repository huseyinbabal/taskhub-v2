package com.huseyin.taskhub.notification.subscription;

import static org.assertj.core.api.Assertions.assertThat;

import com.huseyin.taskhub.proto.notification.v1.SubscribeRequest;
import com.huseyin.taskhub.proto.notification.v1.TaskEvent;
import org.junit.jupiter.api.Test;

/** Filter rules: project ids and assignee are combined with AND; an empty or unset filter matches everything. */
class SubscriptionFilterTest {

    private static final TaskEvent PROJECT_1_ASSIGNEE_7 =
            TaskEvent.newBuilder().setProjectId(1).setAssigneeId(7).build();
    private static final TaskEvent PROJECT_1_UNASSIGNED =
            TaskEvent.newBuilder().setProjectId(1).build();

    @Test
    void emptyFilterMatchesEveryEvent() {
        SubscriptionFilter filter = SubscriptionFilter.from(SubscribeRequest.getDefaultInstance());

        assertThat(filter.matches(PROJECT_1_ASSIGNEE_7)).isTrue();
        assertThat(filter.matches(PROJECT_1_UNASSIGNED)).isTrue();
    }

    @Test
    void projectFilterMatchesAnyListedProject() {
        SubscriptionFilter filter = SubscriptionFilter.from(
                SubscribeRequest.newBuilder().addProjectIds(2).addProjectIds(1).build());

        assertThat(filter.matches(PROJECT_1_ASSIGNEE_7)).isTrue();
        assertThat(filter.matches(TaskEvent.newBuilder().setProjectId(3).build()))
                .isFalse();
    }

    @Test
    void assigneeFilterNeedsThatAssignee() {
        SubscriptionFilter filter = SubscriptionFilter.from(
                SubscribeRequest.newBuilder().setAssigneeId(7).build());

        assertThat(filter.matches(PROJECT_1_ASSIGNEE_7)).isTrue();
        assertThat(filter.matches(PROJECT_1_UNASSIGNED)).isFalse();
    }

    @Test
    void projectAndAssigneeMustBothMatch() {
        SubscriptionFilter filter = SubscriptionFilter.from(
                SubscribeRequest.newBuilder().addProjectIds(2).setAssigneeId(7).build());

        assertThat(filter.matches(PROJECT_1_ASSIGNEE_7)).isFalse();
    }
}
