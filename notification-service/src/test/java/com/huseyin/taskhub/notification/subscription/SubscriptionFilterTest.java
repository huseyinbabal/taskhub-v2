package com.huseyin.taskhub.notification.subscription;

import static org.assertj.core.api.Assertions.assertThat;

import com.huseyin.taskhub.proto.notification.v1.TaskEvent;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Filter rules: the event's project must be one of the allowed projects (an empty set allows none), and an assignee
 * filter, when set, must match too.
 */
class SubscriptionFilterTest {

    private static final TaskEvent PROJECT_1_ASSIGNEE_7 =
            TaskEvent.newBuilder().setProjectId(1).setAssigneeId(7).build();
    private static final TaskEvent PROJECT_1_UNASSIGNED =
            TaskEvent.newBuilder().setProjectId(1).build();

    @Test
    void noAssigneeFilterMatchesAnyAssigneeInAnAllowedProject() {
        SubscriptionFilter filter = new SubscriptionFilter(Set.of(1L), null);

        assertThat(filter.matches(PROJECT_1_ASSIGNEE_7)).isTrue();
        assertThat(filter.matches(PROJECT_1_UNASSIGNED)).isTrue();
    }

    @Test
    void noAllowedProjectsMatchesNothing() {
        SubscriptionFilter filter = new SubscriptionFilter(Set.of(), null);

        assertThat(filter.matches(PROJECT_1_ASSIGNEE_7)).isFalse();
    }

    @Test
    void projectFilterMatchesAnyListedProject() {
        SubscriptionFilter filter = new SubscriptionFilter(Set.of(2L, 1L), null);

        assertThat(filter.matches(PROJECT_1_ASSIGNEE_7)).isTrue();
        assertThat(filter.matches(TaskEvent.newBuilder().setProjectId(3).build()))
                .isFalse();
    }

    @Test
    void assigneeFilterNeedsThatAssignee() {
        SubscriptionFilter filter = new SubscriptionFilter(Set.of(1L), 7L);

        assertThat(filter.matches(PROJECT_1_ASSIGNEE_7)).isTrue();
        assertThat(filter.matches(PROJECT_1_UNASSIGNED)).isFalse();
    }

    @Test
    void projectAndAssigneeMustBothMatch() {
        SubscriptionFilter filter = new SubscriptionFilter(Set.of(2L), 7L);

        assertThat(filter.matches(PROJECT_1_ASSIGNEE_7)).isFalse();
    }
}
