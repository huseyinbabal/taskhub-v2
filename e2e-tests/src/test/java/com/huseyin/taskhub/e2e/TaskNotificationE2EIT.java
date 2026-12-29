package com.huseyin.taskhub.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.huseyin.taskhub.proto.notification.v1.NotificationServiceGrpc;
import com.huseyin.taskhub.proto.notification.v1.SubscribeRequest;
import com.huseyin.taskhub.proto.notification.v1.TaskEvent;
import com.huseyin.taskhub.proto.notification.v1.TaskEventType;
import com.jayway.jsonpath.JsonPath;
import io.grpc.Context;
import io.grpc.ManagedChannel;
import io.grpc.Metadata;
import io.grpc.netty.NettyChannelBuilder;
import io.grpc.stub.MetadataUtils;
import io.grpc.stub.StreamObserver;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.awaitility.core.ConditionTimeoutException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Both services as they ship: their executable jars, started as separate JVMs, talking over real HTTP and gRPC, with
 * PostgreSQL in a container (SPEC § Session 3, test-strategy: E2E, happy paths only).
 *
 * <p>Each test starts the processes it needs, so the tests don't depend on each other's order.
 */
@Timeout(value = 3, unit = TimeUnit.MINUTES)
class TaskNotificationE2EIT {

    /** Throwaway key shared by both apps, like JWT_SECRET in a real deployment. */
    private static final String JWT_SECRET = "e2e-only-insecure-jwt-secret-0123456789abcdef";

    private static final PostgreSQLContainer postgres =
            new PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine"));
    private static final HttpClient http = HttpClient.newHttpClient();
    private static final int apiPort = AppProcess.freePort();
    private static final int notificationHttpPort = AppProcess.freePort();
    private static final int grpcPort = AppProcess.freePort();

    private static AppProcess api;
    private static AppProcess notifications;
    private static ManagedChannel channel;

    @BeforeAll
    static void startPostgresAndTaskApi() {
        postgres.start();
        api = new AppProcess(
                "taskhub-api",
                "e2e.taskhub-api.jar",
                Map.of("JWT_SECRET", JWT_SECRET),
                List.of(
                        "--server.port=" + apiPort,
                        "--spring.datasource.url=" + postgres.getJdbcUrl(),
                        "--spring.datasource.username=" + postgres.getUsername(),
                        "--spring.datasource.password=" + postgres.getPassword(),
                        "--spring.grpc.client.channel.notification.target=localhost:" + grpcPort));
        notifications = new AppProcess(
                "notification-service",
                "e2e.notification-service.jar",
                Map.of("JWT_SECRET", JWT_SECRET),
                List.of(
                        "--server.port=" + notificationHttpPort,
                        "--spring.grpc.server.port=" + grpcPort,
                        "--taskhub.task-api.base-url=http://localhost:" + apiPort));
        api.start();
        awaitHealthy(api, "http://localhost:" + apiPort + "/actuator/health/readiness");
        channel = NettyChannelBuilder.forAddress("localhost", grpcPort)
                .usePlaintext()
                .build();
    }

    @AfterAll
    static void stopEverything() throws InterruptedException {
        if (channel != null) {
            channel.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
        }
        if (notifications != null) {
            notifications.stop();
        }
        if (api != null) {
            api.stop();
        }
        postgres.stop();
    }

    @Test
    void taskCreatedOverRestReachesASubscriberWithinOneSecond() throws Exception {
        startNotificationService();
        User alice = registerAndLogin();
        long project = createProject(alice, "E2E project");
        List<TaskEvent> received = new CopyOnWriteArrayList<>();
        Context.CancellableContext stream = subscribe(alice, project, received);
        try {
            // Opening the stream is asynchronous (the server checks membership with taskhub-api first), and after a
            // restart taskhub-api's channel may still be reconnecting. Warm-up tasks prove the whole path is live
            // before the measured one.
            awaitPathIsLive(alice, project, received);

            long taskId = createTask(alice, project, "Measured task");

            awaitOrShowLogs(
                    Duration.ofSeconds(1),
                    () -> received.stream()
                            .anyMatch(e ->
                                    e.getTaskId() == taskId && e.getType() == TaskEventType.TASK_EVENT_TYPE_CREATED));
            TaskEvent event = received.stream()
                    .filter(e -> e.getTaskId() == taskId)
                    .findFirst()
                    .orElseThrow();
            assertThat(event.getProjectId()).isEqualTo(project);
            assertThat(event.getTitle()).isEqualTo("Measured task");
            assertThat(event.getActorId()).isEqualTo(alice.id());
            assertThat(UUID.fromString(event.getEventId())).isNotNull();
        } finally {
            stream.cancel(null);
        }
    }

    @Test
    void restKeepsWorkingWhileNotificationServiceIsDown() throws Exception {
        notifications.stop();
        User bob = registerAndLogin();
        long project = createProject(bob, "Offline project");
        double before = publishFailures(bob);

        createTask(bob, project, "Nobody is listening");

        assertThat(publishFailures(bob)).isEqualTo(before + 1);
    }

    @Test
    void everyLogLineIsAJsonObject() throws Exception {
        startNotificationService();
        notifications.stop();

        for (AppProcess app : List.of(api, notifications)) {
            assertThat(app.logLines())
                    .as(app + " log")
                    .isNotEmpty()
                    .allSatisfy(line -> assertThat(JsonPath.<String>read(line, "$.service.name"))
                            .isEqualTo(app.toString()));
        }
    }

    // --- processes -------------------------------------------------------------------------------------------------

    private static void startNotificationService() {
        notifications.start();
        awaitHealthy(notifications, "http://localhost:" + notificationHttpPort + "/actuator/health");
    }

    private static void awaitHealthy(AppProcess app, String healthUrl) {
        try {
            await().atMost(Duration.ofSeconds(90))
                    .pollInterval(Duration.ofMillis(250))
                    .ignoreExceptions()
                    .failFast(app + " exited", () -> !app.isRunning())
                    .until(() -> get(healthUrl, null).statusCode() == 200);
        } catch (ConditionTimeoutException | org.awaitility.core.TerminalFailureException e) {
            throw new AssertionError(e.getMessage() + "\n" + app.logTail(), e);
        }
    }

    private static void awaitOrShowLogs(Duration atMost, java.util.concurrent.Callable<Boolean> condition) {
        try {
            await().atMost(atMost).pollInterval(Duration.ofMillis(10)).until(condition);
        } catch (ConditionTimeoutException e) {
            throw new AssertionError(e.getMessage() + "\n" + api.logTail() + "\n" + notifications.logTail(), e);
        }
    }

    private void awaitPathIsLive(User user, long project, List<TaskEvent> received) {
        AtomicInteger warmUps = new AtomicInteger();
        try {
            await().atMost(Duration.ofSeconds(30))
                    .pollInterval(Duration.ofMillis(300))
                    .until(() -> {
                        createTask(user, project, "warm-up " + warmUps.incrementAndGet());
                        return received.stream().anyMatch(e -> e.getTitle().startsWith("warm-up"));
                    });
        } catch (ConditionTimeoutException e) {
            throw new AssertionError("no warm-up event arrived\n" + api.logTail() + "\n" + notifications.logTail(), e);
        }
    }

    // --- gRPC ------------------------------------------------------------------------------------------------------

    private static Context.CancellableContext subscribe(User user, long project, List<TaskEvent> received) {
        Metadata headers = new Metadata();
        headers.put(Metadata.Key.of("authorization", Metadata.ASCII_STRING_MARSHALLER), "Bearer " + user.token());
        Context.CancellableContext context = Context.current().withCancellation();
        context.run(() -> NotificationServiceGrpc.newStub(channel)
                .withInterceptors(MetadataUtils.newAttachHeadersInterceptor(headers))
                .subscribeTaskEvents(
                        SubscribeRequest.newBuilder().addProjectIds(project).build(), new StreamObserver<>() {
                            @Override
                            public void onNext(TaskEvent event) {
                                received.add(event);
                            }

                            @Override
                            public void onError(Throwable t) {}

                            @Override
                            public void onCompleted() {}
                        }));
        return context;
    }

    // --- REST ------------------------------------------------------------------------------------------------------

    private record User(long id, String token) {}

    private static User registerAndLogin() throws Exception {
        String username = "e2e-" + UUID.randomUUID().toString().substring(0, 8);
        String password = "e2e-password-" + UUID.randomUUID();
        HttpResponse<String> registered =
                post("/api/v1/auth/register", null, """
                {"username":"%s","email":"%s@example.com","password":"%s"}
                """.formatted(username, username, password));
        assertThat(registered.statusCode()).as(registered.body()).isEqualTo(201);

        HttpResponse<String> login = post("/api/v1/auth/login", null, """
                {"username":"%s","password":"%s"}
                """.formatted(username, password));
        assertThat(login.statusCode()).as(login.body()).isEqualTo(200);
        String token = JsonPath.read(login.body(), "$.accessToken");

        HttpResponse<String> me = get("http://localhost:" + apiPort + "/api/v1/users/me", token);
        return new User(JsonPath.<Number>read(me.body(), "$.id").longValue(), token);
    }

    private static long createProject(User owner, String name) throws Exception {
        HttpResponse<String> response = post("/api/v1/projects", owner.token(), "{\"name\":\"%s\"}".formatted(name));
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        return JsonPath.<Number>read(response.body(), "$.id").longValue();
    }

    private static long createTask(User user, long project, String title) throws Exception {
        HttpResponse<String> response = post(
                "/api/v1/projects/%d/tasks".formatted(project),
                user.token(),
                "{\"title\":\"%s\",\"priority\":\"MEDIUM\"}".formatted(title));
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        return JsonPath.<Number>read(response.body(), "$.id").longValue();
    }

    /** {@code taskhub_notification_publish_failures_total}, summed over its labels, as Prometheus scrapes it. */
    private static double publishFailures(User user) throws Exception {
        HttpResponse<String> metrics = get("http://localhost:" + apiPort + "/actuator/prometheus", user.token());
        assertThat(metrics.statusCode()).isEqualTo(200);
        return metrics.body()
                .lines()
                .filter(line -> line.startsWith("taskhub_notification_publish_failures_total"))
                .mapToDouble(line -> Double.parseDouble(line.substring(line.lastIndexOf(' ') + 1)))
                .sum();
    }

    private static HttpResponse<String> post(String path, String token, String json) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + apiPort + path))
                .header("Content-Type", "application/json")
                .timeout(Duration.ofSeconds(10))
                .POST(HttpRequest.BodyPublishers.ofString(json));
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static HttpResponse<String> get(String url, String token) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(10))
                .GET();
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
}
