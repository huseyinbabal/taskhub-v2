package com.huseyin.taskhub.task;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.huseyin.taskhub.common.ConflictException;
import com.huseyin.taskhub.common.ForbiddenException;
import com.huseyin.taskhub.project.ProjectAccess;
import com.huseyin.taskhub.user.CurrentUser;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.OptimisticLockingFailureException;

/** Which event each mutation publishes. TaskIT and TaskChangeIT cover the rest of the behaviour. */
class TaskServiceTest {

    private static final long PROJECT = 1;
    private static final long TASK = 2;
    private static final CurrentUser USER = new CurrentUser(3L, false);

    private final TaskRepository tasks = mock();
    private final ProjectAccess access = mock();
    private final List<Object> published = new ArrayList<>();
    private final TaskService service = new TaskService(tasks, mock(), access, published::add);
    private final Task task = new Task(PROJECT, "Title", null, TaskPriority.LOW, 4L, null, USER.id());

    @BeforeEach
    void taskExists() {
        when(tasks.findByIdAndProjectId(TASK, PROJECT)).thenReturn(Optional.of(task));
    }

    @Test
    void createPublishesOneCreatedEventWithTheTasksData() {
        service.create(PROJECT, new CreateTaskRequest("New", null, TaskPriority.HIGH, 5L, null), USER);

        assertThat(published).singleElement().isInstanceOfSatisfying(TaskChangedEvent.class, event -> {
            assertThat(event.type()).isEqualTo(TaskChangedEvent.Type.CREATED);
            assertThat(event.projectId()).isEqualTo(PROJECT);
            assertThat(event.title()).isEqualTo("New");
            assertThat(event.status()).isEqualTo(TaskStatus.TODO);
            assertThat(event.assigneeId()).isEqualTo(5L);
            assertThat(event.actorId()).isEqualTo(USER.id());
            assertThat(event.occurredAt()).isNotNull();
        });
    }

    @Test
    void updatePublishesOneUpdatedEvent() {
        service.update(PROJECT, TASK, update(4L, 0), USER);

        assertThat(types()).containsExactly(TaskChangedEvent.Type.UPDATED);
    }

    @Test
    void updateThatChangesTheAssigneePublishesOneAssignedEvent() {
        service.update(PROJECT, TASK, update(5L, 0), USER);
        assertThat(types()).containsExactly(TaskChangedEvent.Type.ASSIGNED);

        published.clear();
        service.update(PROJECT, TASK, update(null, 0), USER);
        assertThat(types()).containsExactly(TaskChangedEvent.Type.ASSIGNED);
    }

    @Test
    void statusChangePublishesOneEventWithTheNewStatus() {
        service.changeStatus(PROJECT, TASK, TaskStatus.DONE, USER);

        assertThat(types()).containsExactly(TaskChangedEvent.Type.STATUS_CHANGED);
        assertThat(((TaskChangedEvent) published.getFirst()).status()).isEqualTo(TaskStatus.DONE);
    }

    @Test
    void deletePublishesOneDeletedEvent() {
        service.delete(PROJECT, TASK, USER);

        assertThat(types()).containsExactly(TaskChangedEvent.Type.DELETED);
    }

    @Test
    void nothingIsPublishedWhenNothingChanges() {
        service.changeStatus(PROJECT, TASK, TaskStatus.TODO, USER);

        assertThat(published).isEmpty();
    }

    @Test
    void nothingIsPublishedWhenTheMutationFails() {
        assertThatThrownBy(() -> service.update(PROJECT, TASK, update(4L, 1), USER))
                .isInstanceOf(ConflictException.class);

        assertThatThrownBy(() -> service.delete(PROJECT, TASK, new CurrentUser(99L, false)))
                .isInstanceOf(ForbiddenException.class);

        when(tasks.saveAndFlush(any())).thenThrow(new OptimisticLockingFailureException("stale"));
        assertThatThrownBy(() -> service.changeStatus(PROJECT, TASK, TaskStatus.DONE, USER))
                .isInstanceOf(OptimisticLockingFailureException.class);

        doThrow(new OptimisticLockingFailureException("stale")).when(tasks).flush();
        assertThatThrownBy(() -> service.delete(PROJECT, TASK, USER))
                .isInstanceOf(OptimisticLockingFailureException.class);

        doThrow(new ForbiddenException("no")).when(access).requireMember(PROJECT, USER);
        assertThatThrownBy(() ->
                        service.create(PROJECT, new CreateTaskRequest("New", null, TaskPriority.LOW, null, null), USER))
                .isInstanceOf(ForbiddenException.class);

        assertThat(published).isEmpty();
    }

    private static UpdateTaskRequest update(Long assigneeId, int version) {
        return new UpdateTaskRequest("New", null, TaskPriority.HIGH, assigneeId, null, version);
    }

    private List<TaskChangedEvent.Type> types() {
        return published.stream()
                .map(event -> ((TaskChangedEvent) event).type())
                .toList();
    }
}
