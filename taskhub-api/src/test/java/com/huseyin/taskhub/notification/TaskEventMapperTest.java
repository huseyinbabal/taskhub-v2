package com.huseyin.taskhub.notification;

import static org.assertj.core.api.Assertions.assertThat;

import com.huseyin.taskhub.proto.notification.v1.TaskEvent;
import com.huseyin.taskhub.proto.notification.v1.TaskEventType;
import com.huseyin.taskhub.task.TaskChangedEvent;
import com.huseyin.taskhub.task.TaskStatus;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class TaskEventMapperTest {

    private static final Instant AT = Instant.parse("2026-12-08T10:15:30.123456789Z");

    @Test
    void mapsEveryField() {
        TaskEvent event = TaskEventMapper.toProto(new TaskChangedEvent(
                TaskChangedEvent.Type.ASSIGNED, 42L, 7L, "Write docs", TaskStatus.IN_PROGRESS, 3L, 1L, AT));

        assertThat(UUID.fromString(event.getEventId())).isNotNull();
        assertThat(event.getType()).isEqualTo(TaskEventType.TASK_EVENT_TYPE_ASSIGNED);
        assertThat(event.getTaskId()).isEqualTo(42);
        assertThat(event.getProjectId()).isEqualTo(7);
        assertThat(event.getTitle()).isEqualTo("Write docs");
        assertThat(event.getStatus())
                .isEqualTo(com.huseyin.taskhub.proto.notification.v1.TaskStatus.TASK_STATUS_IN_PROGRESS);
        assertThat(event.getAssigneeId()).isEqualTo(3);
        assertThat(event.getActorId()).isEqualTo(1);
        assertThat(event.getOccurredAt().getSeconds()).isEqualTo(AT.getEpochSecond());
        assertThat(event.getOccurredAt().getNanos()).isEqualTo(AT.getNano());
    }

    @Test
    void unassignedTaskLeavesAssigneeUnset() {
        TaskEvent event = TaskEventMapper.toProto(
                new TaskChangedEvent(TaskChangedEvent.Type.CREATED, 42L, 7L, "t", TaskStatus.TODO, null, 1L, AT));

        assertThat(event.hasAssigneeId()).isFalse();
    }

    @Test
    void everyPublishGetsItsOwnEventId() {
        TaskChangedEvent change =
                new TaskChangedEvent(TaskChangedEvent.Type.UPDATED, 42L, 7L, "t", TaskStatus.TODO, null, 1L, AT);

        assertThat(TaskEventMapper.toProto(change).getEventId())
                .isNotEqualTo(TaskEventMapper.toProto(change).getEventId());
    }

    @ParameterizedTest
    @EnumSource(TaskChangedEvent.Type.class)
    void everyChangeTypeHasAProtoType(TaskChangedEvent.Type type) {
        TaskEvent event =
                TaskEventMapper.toProto(new TaskChangedEvent(type, 1L, 1L, "t", TaskStatus.TODO, null, 1L, AT));

        assertThat(event.getType().name()).isEqualTo("TASK_EVENT_TYPE_" + type.name());
    }

    @ParameterizedTest
    @EnumSource(TaskStatus.class)
    void everyStatusHasAProtoStatus(TaskStatus status) {
        TaskEvent event = TaskEventMapper.toProto(
                new TaskChangedEvent(TaskChangedEvent.Type.UPDATED, 1L, 1L, "t", status, null, 1L, AT));

        assertThat(event.getStatus().name()).isEqualTo("TASK_STATUS_" + status.name());
    }
}
