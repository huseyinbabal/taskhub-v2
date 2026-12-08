package com.huseyin.taskhub.notification;

import com.google.protobuf.Timestamp;
import com.huseyin.taskhub.proto.notification.v1.TaskEvent;
import com.huseyin.taskhub.proto.notification.v1.TaskEventType;
import com.huseyin.taskhub.proto.notification.v1.TaskStatus;
import com.huseyin.taskhub.task.TaskChangedEvent;
import java.util.UUID;

/** Domain event → wire contract ({@code taskhub.notification.v1.TaskEvent}). */
final class TaskEventMapper {

    private TaskEventMapper() {}

    static TaskEvent toProto(TaskChangedEvent change) {
        TaskEvent.Builder event = TaskEvent.newBuilder()
                .setEventId(UUID.randomUUID().toString())
                .setType(type(change.type()))
                .setTaskId(change.taskId())
                .setProjectId(change.projectId())
                .setTitle(change.title())
                .setStatus(status(change.status()))
                .setActorId(change.actorId())
                .setOccurredAt(Timestamp.newBuilder()
                        .setSeconds(change.occurredAt().getEpochSecond())
                        .setNanos(change.occurredAt().getNano()));
        if (change.assigneeId() != null) {
            event.setAssigneeId(change.assigneeId());
        }
        return event.build();
    }

    private static TaskEventType type(TaskChangedEvent.Type type) {
        return switch (type) {
            case CREATED -> TaskEventType.TASK_EVENT_TYPE_CREATED;
            case UPDATED -> TaskEventType.TASK_EVENT_TYPE_UPDATED;
            case ASSIGNED -> TaskEventType.TASK_EVENT_TYPE_ASSIGNED;
            case STATUS_CHANGED -> TaskEventType.TASK_EVENT_TYPE_STATUS_CHANGED;
            case DELETED -> TaskEventType.TASK_EVENT_TYPE_DELETED;
        };
    }

    private static TaskStatus status(com.huseyin.taskhub.task.TaskStatus status) {
        return switch (status) {
            case TODO -> TaskStatus.TASK_STATUS_TODO;
            case IN_PROGRESS -> TaskStatus.TASK_STATUS_IN_PROGRESS;
            case DONE -> TaskStatus.TASK_STATUS_DONE;
        };
    }
}
