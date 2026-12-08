package com.huseyin.taskhub.proto;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.protobuf.Descriptors.Descriptor;
import com.google.protobuf.Descriptors.EnumDescriptor;
import com.google.protobuf.Descriptors.FieldDescriptor;
import com.google.protobuf.Descriptors.FileDescriptor;
import com.google.protobuf.Descriptors.MethodDescriptor;
import com.google.protobuf.Descriptors.ServiceDescriptor;
import com.huseyin.taskhub.proto.notification.v1.NotificationProto;
import com.huseyin.taskhub.proto.notification.v1.NotificationServiceGrpc;
import com.huseyin.taskhub.proto.notification.v1.TaskEvent;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Guards the SPEC § Session 3 contract rules on the generated descriptor: a versioned package, an UNSPECIFIED zero value
 * first in every enum, the two RPC shapes, and the field tags of {@code TaskEvent}. Tags must never change, so they are
 * pinned here; a new field means adding a line, never editing one.
 */
class NotificationContractTest {

    private final FileDescriptor file = NotificationProto.getDescriptor();

    @Test
    void packageIsVersioned() {
        assertThat(file.getPackage()).isEqualTo("taskhub.notification.v1");
    }

    @Test
    void everyEnumStartsWithUnspecifiedZero() {
        assertThat(file.getEnumTypes()).isNotEmpty();
        for (EnumDescriptor type : file.getEnumTypes()) {
            assertThat(type.getValues().getFirst().getNumber())
                    .as("%s first value", type.getName())
                    .isZero();
            assertThat(type.getValues().getFirst().getName())
                    .as("%s first value", type.getName())
                    .endsWith("_UNSPECIFIED");
        }
    }

    @Test
    void publishIsUnaryAndSubscribeIsServerStreaming() {
        ServiceDescriptor service = file.findServiceByName("NotificationService");

        MethodDescriptor publish = service.findMethodByName("PublishTaskEvent");
        assertThat(publish.getInputType().getName()).isEqualTo("TaskEvent");
        assertThat(publish.getOutputType().getName()).isEqualTo("PublishAck");
        assertThat(publish.isClientStreaming()).isFalse();
        assertThat(publish.isServerStreaming()).isFalse();

        MethodDescriptor subscribe = service.findMethodByName("SubscribeTaskEvents");
        assertThat(subscribe.getInputType().getName()).isEqualTo("SubscribeRequest");
        assertThat(subscribe.getOutputType().getName()).isEqualTo("TaskEvent");
        assertThat(subscribe.isClientStreaming()).isFalse();
        assertThat(subscribe.isServerStreaming()).isTrue();
    }

    @Test
    void grpcStubsAreGenerated() {
        assertThat(NotificationServiceGrpc.getServiceDescriptor().getName())
                .isEqualTo("taskhub.notification.v1.NotificationService");
    }

    @Test
    void taskEventFieldTagsArePinned() {
        assertThat(tags(TaskEvent.getDescriptor()))
                .containsExactly(
                        Map.entry("event_id", 1),
                        Map.entry("type", 2),
                        Map.entry("task_id", 3),
                        Map.entry("project_id", 4),
                        Map.entry("title", 5),
                        Map.entry("status", 6),
                        Map.entry("assignee_id", 7),
                        Map.entry("actor_id", 8),
                        Map.entry("occurred_at", 9));
    }

    @Test
    void unassignedTaskIsDistinguishableFromAssigneeZero() {
        FieldDescriptor assignee = TaskEvent.getDescriptor().findFieldByName("assignee_id");
        assertThat(assignee.hasPresence()).isTrue();

        assertThat(TaskEvent.newBuilder().build().hasAssigneeId()).isFalse();
    }

    @Test
    void subscribeRequestFiltersByProjectsAndAssignee() {
        Descriptor request = file.findMessageTypeByName("SubscribeRequest");
        assertThat(tags(request)).containsExactly(Map.entry("project_ids", 1), Map.entry("assignee_id", 2));
        assertThat(request.findFieldByName("project_ids").isRepeated()).isTrue();
        assertThat(request.findFieldByName("assignee_id").hasPresence()).isTrue();
    }

    private static Map<String, Integer> tags(Descriptor message) {
        Map<String, Integer> tags = new LinkedHashMap<>();
        message.getFields().forEach(field -> tags.put(field.getName(), field.getNumber()));
        return tags;
    }
}
