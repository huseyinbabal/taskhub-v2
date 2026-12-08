package com.huseyin.taskhub.task;

import static com.huseyin.taskhub.TestUsers.as;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.huseyin.taskhub.TestUsers;
import com.huseyin.taskhub.TestcontainersConfiguration;
import com.huseyin.taskhub.notification.FakeNotificationService;
import com.huseyin.taskhub.proto.notification.v1.TaskEvent;
import com.huseyin.taskhub.proto.notification.v1.TaskEventType;
import com.huseyin.taskhub.proto.notification.v1.TaskStatus;
import com.huseyin.taskhub.user.CurrentUser;
import com.jayway.jsonpath.JsonPath;
import io.grpc.Server;
import io.grpc.Status;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Task changes reach notification-service after the commit, best effort (SPEC § Session 3, client behaviour). A fake
 * NotificationService on a local port stands in for the real one.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class TaskNotificationIT {

    private static final FakeNotificationService notifications = new FakeNotificationService();
    private static final Server server = FakeNotificationService.start(notifications);

    @DynamicPropertySource
    static void notificationTarget(DynamicPropertyRegistry registry) {
        registry.add("spring.grpc.client.channel.notification.target", () -> "localhost:" + server.getPort());
    }

    @AfterAll
    static void stopServer() {
        server.shutdownNow();
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    TaskService tasks;

    @Autowired
    TransactionTemplate transaction;

    @Autowired
    MeterRegistry meters;

    private long owner;
    private long project;

    @BeforeEach
    void setUp() throws Exception {
        notifications.reset();
        owner = TestUsers.insert(jdbc);
        project = createProject();
    }

    @Test
    void createdTaskIsPublishedWithItsDetails() throws Exception {
        long taskId = createTask("Ship T19", owner);

        await().atMost(Duration.ofSeconds(1)).until(() -> notifications.received.size() == 1);
        TaskEvent event = notifications.received.getFirst();
        assertThat(UUID.fromString(event.getEventId())).isNotNull();
        assertThat(event.getType()).isEqualTo(TaskEventType.TASK_EVENT_TYPE_CREATED);
        assertThat(event.getTaskId()).isEqualTo(taskId);
        assertThat(event.getProjectId()).isEqualTo(project);
        assertThat(event.getTitle()).isEqualTo("Ship T19");
        assertThat(event.getStatus()).isEqualTo(TaskStatus.TASK_STATUS_TODO);
        assertThat(event.getAssigneeId()).isEqualTo(owner);
        assertThat(event.getActorId()).isEqualTo(owner);
        assertThat(event.getOccurredAt().getSeconds()).isPositive();
    }

    @Test
    void statusChangeIsPublishedWithTheNewStatus() throws Exception {
        long taskId = createTask("Move me", null);
        mvc.perform(patch("/api/v1/projects/{p}/tasks/{t}/status", project, taskId)
                        .with(as(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"IN_PROGRESS\"}"))
                .andExpect(status().isOk());

        await().atMost(Duration.ofSeconds(1)).until(() -> notifications.received.size() == 2);
        TaskEvent changed = notifications.received.get(1);
        assertThat(changed.getType()).isEqualTo(TaskEventType.TASK_EVENT_TYPE_STATUS_CHANGED);
        assertThat(changed.getStatus()).isEqualTo(TaskStatus.TASK_STATUS_IN_PROGRESS);
        assertThat(changed.hasAssigneeId()).isFalse();
    }

    @Test
    void rolledBackTransactionPublishesNothing() throws Exception {
        transaction.executeWithoutResult(status -> {
            tasks.create(
                    project,
                    new CreateTaskRequest("rolled back", null, TaskPriority.LOW, null, null),
                    new CurrentUser(owner, false));
            status.setRollbackOnly();
        });
        // A committed change afterwards proves the publisher is working, so "nothing arrived" means something.
        createTask("committed", null);

        await().atMost(Duration.ofSeconds(1)).until(() -> notifications.received.size() == 1);
        assertThat(notifications.received).extracting(TaskEvent::getTitle).containsExactly("committed");
    }

    @Test
    void everyCallCarriesTheConfiguredDeadline() throws Exception {
        createTask("with deadline", null);

        await().atMost(Duration.ofSeconds(1)).until(() -> notifications.deadlinesMillis.size() == 1);
        assertThat(notifications.deadlinesMillis.getFirst()).isBetween(1L, 500L);
    }

    @Test
    void failingNotificationServiceStillReturns201AndCountsTheFailure() throws Exception {
        notifications.failWith(Status.INTERNAL);
        double before = failures();

        createTask("server error", null);

        assertThat(failures()).isEqualTo(before + 1);
    }

    @Test
    // Without a deadline the request would wait forever; fail instead of hanging the build.
    @Timeout(value = 10, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void hangingNotificationServiceIsCutOffByTheDeadline() throws Exception {
        notifications.hang();
        double before = failures();

        long started = System.nanoTime();
        createTask("stuck server", null);
        Duration took = Duration.ofNanos(System.nanoTime() - started);

        assertThat(took).isLessThan(Duration.ofSeconds(2));
        assertThat(failures()).isEqualTo(before + 1);
        assertThat(notifications.deadlinesMillis.getFirst()).isBetween(1L, 500L);
    }

    private double failures() {
        return meters.find("taskhub.notification.publish.failures").counters().stream()
                .mapToDouble(Counter::count)
                .sum();
    }

    private long createTask(String title, Long assignee) throws Exception {
        String body = mvc.perform(post("/api/v1/projects/{p}/tasks", project)
                        .with(as(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(
                                "{\"title\":\"%s\",\"priority\":\"LOW\",\"assigneeId\":%s}".formatted(title, assignee)))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return JsonPath.<Integer>read(body, "$.id");
    }

    private long createProject() throws Exception {
        String body = mvc.perform(post("/api/v1/projects")
                        .with(as(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"P\"}"))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return JsonPath.<Integer>read(body, "$.id");
    }
}
