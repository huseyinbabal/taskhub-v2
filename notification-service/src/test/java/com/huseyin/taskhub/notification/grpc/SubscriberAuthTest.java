package com.huseyin.taskhub.notification.grpc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.huseyin.taskhub.notification.TestTokens;
import com.huseyin.taskhub.notification.config.NotificationProperties;
import com.huseyin.taskhub.notification.membership.ProjectMembership;
import com.huseyin.taskhub.notification.subscription.SubscriberRegistry;
import com.huseyin.taskhub.proto.notification.v1.NotificationServiceGrpc;
import com.huseyin.taskhub.proto.notification.v1.NotificationServiceGrpc.NotificationServiceBlockingStub;
import com.huseyin.taskhub.proto.notification.v1.SubscribeRequest;
import com.huseyin.taskhub.proto.notification.v1.TaskEvent;
import com.huseyin.taskhub.proto.notification.v1.TaskEventType;
import io.grpc.Context;
import io.grpc.ManagedChannel;
import io.grpc.Metadata;
import io.grpc.Server;
import io.grpc.ServerInterceptors;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import io.grpc.stub.MetadataUtils;
import io.grpc.stub.StreamObserver;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * SubscribeTaskEvents needs a valid user token (JwtAuthInterceptor) and only sees projects the user belongs to (ADR
 * 0003). PublishTaskEvent needs no token: Istio guards it.
 */
class SubscriberAuthTest {

    private static final Metadata.Key<String> AUTHORIZATION =
            Metadata.Key.of("authorization", Metadata.ASCII_STRING_MARSHALLER);

    private final SubscriberRegistry registry = new SubscriberRegistry();
    private final AtomicReference<String> forwardedToken = new AtomicReference<>();
    private final List<Context.CancellableContext> openStreams = new CopyOnWriteArrayList<>();

    /** User 1 belongs to projects 1 and 2; user 2 to none. */
    private volatile ProjectMembership membership = (token, requested) -> {
        forwardedToken.set(token);
        Set<Long> mine = token.equals(TestTokens.forUserCached(1)) ? Set.of(1L, 2L) : Set.of();
        if (requested.isEmpty()) {
            return mine;
        }
        if (!mine.containsAll(requested)) {
            throw Status.PERMISSION_DENIED.withDescription("not a member").asRuntimeException();
        }
        return requested;
    };

    private Server server;
    private ManagedChannel channel;

    @BeforeEach
    void startServer() throws Exception {
        String name = InProcessServerBuilder.generateName();
        NotificationGrpcService service = new NotificationGrpcService(
                registry,
                new NotificationProperties(256),
                (token, requested) -> membership.allowedProjects(token, requested));
        server = InProcessServerBuilder.forName(name)
                .addService(ServerInterceptors.intercept(service, new JwtAuthInterceptor(TestTokens.decoder())))
                .build()
                .start();
        channel = InProcessChannelBuilder.forName(name).build();
    }

    @AfterEach
    void stopServer() throws Exception {
        openStreams.forEach(stream -> stream.cancel(null));
        channel.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
        server.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
    }

    @Test
    void subscribeWithoutTokenIsUnauthenticated() {
        assertSubscribeFails(null, SubscribeRequest.getDefaultInstance(), Status.Code.UNAUTHENTICATED);
    }

    @Test
    void subscribeWithAnInvalidTokenIsUnauthenticated() {
        for (String header : List.of(
                "Bearer not-a-jwt",
                "Bearer ",
                "Basic dXNlcjpwYXNz",
                TestTokens.forUser(1), // no "Bearer " prefix
                "Bearer " + TestTokens.signedWithOtherKey(1),
                "Bearer " + TestTokens.expiredForUser(1),
                "Bearer " + TestTokens.withSubject("alice"))) {
            assertSubscribeFails(header, SubscribeRequest.getDefaultInstance(), Status.Code.UNAUTHENTICATED);
        }
        assertThat(registry.size()).isZero();
    }

    @Test
    void validTokenOpensTheStreamAndIsForwardedToTheMembershipCheck() {
        String token = TestTokens.forUserCached(1);

        subscribe("Bearer " + token, SubscribeRequest.getDefaultInstance(), new Received());

        await().atMost(Duration.ofSeconds(1)).until(() -> registry.size() == 1);
        assertThat(forwardedToken).hasValue(token);
    }

    @Test
    void bearerSchemeIsCaseInsensitive() {
        subscribe("bearer " + TestTokens.forUserCached(1), SubscribeRequest.getDefaultInstance(), new Received());

        await().atMost(Duration.ofSeconds(1)).until(() -> registry.size() == 1);
    }

    @Test
    void subscribingToAProjectTheUserIsNotInIsPermissionDenied() {
        SubscribeRequest otherProject =
                SubscribeRequest.newBuilder().addProjectIds(1).addProjectIds(3).build();

        assertSubscribeFails("Bearer " + TestTokens.forUserCached(1), otherProject, Status.Code.PERMISSION_DENIED);
        assertThat(registry.size()).isZero();
    }

    @Test
    void noProjectFilterMeansOnlyTheUsersOwnProjects() {
        Received received = new Received();
        subscribe("Bearer " + TestTokens.forUserCached(1), SubscribeRequest.getDefaultInstance(), received);
        await().atMost(Duration.ofSeconds(1)).until(() -> registry.size() == 1);

        TaskEvent mine = event(2);
        assertThat(publisher().publishTaskEvent(event(3)).getDeliveredCount()).isZero();
        assertThat(publisher().publishTaskEvent(mine).getDeliveredCount()).isEqualTo(1);

        await().atMost(Duration.ofSeconds(1))
                .untilAsserted(() -> assertThat(received.events).containsExactly(mine));
    }

    @Test
    void userWithoutProjectsReceivesNothing() {
        subscribe("Bearer " + TestTokens.forUserCached(2), SubscribeRequest.getDefaultInstance(), new Received());
        await().atMost(Duration.ofSeconds(1)).until(() -> registry.size() == 1);

        assertThat(publisher().publishTaskEvent(event(1)).getDeliveredCount()).isZero();
    }

    @Test
    void membershipCheckFailureIsPassedOnToTheSubscriber() {
        membership = (token, requested) -> {
            throw Status.UNAVAILABLE.withDescription("task-api unreachable").asRuntimeException();
        };

        assertSubscribeFails(
                "Bearer " + TestTokens.forUserCached(1),
                SubscribeRequest.getDefaultInstance(),
                Status.Code.UNAVAILABLE);
        assertThat(registry.size()).isZero();
    }

    @Test
    void publishNeedsNoToken() {
        assertThat(publisher().publishTaskEvent(event(1)).getDeliveredCount()).isZero();
    }

    private void assertSubscribeFails(String authorization, SubscribeRequest request, Status.Code expected) {
        NotificationServiceBlockingStub stub =
                NotificationServiceGrpc.newBlockingStub(channel).withDeadlineAfter(5, TimeUnit.SECONDS);
        if (authorization != null) {
            Metadata headers = new Metadata();
            headers.put(AUTHORIZATION, authorization);
            stub = stub.withInterceptors(MetadataUtils.newAttachHeadersInterceptor(headers));
        }
        NotificationServiceBlockingStub finalStub = stub;
        assertThatThrownBy(() -> finalStub.subscribeTaskEvents(request).hasNext())
                .as("subscribe with %s", authorization)
                .isInstanceOfSatisfying(
                        StatusRuntimeException.class,
                        e -> assertThat(e.getStatus().getCode()).isEqualTo(expected));
    }

    private void subscribe(String authorization, SubscribeRequest request, Received received) {
        Metadata headers = new Metadata();
        headers.put(AUTHORIZATION, authorization);
        Context.CancellableContext context = Context.current().withCancellation();
        openStreams.add(context);
        context.run(() -> NotificationServiceGrpc.newStub(channel)
                .withInterceptors(MetadataUtils.newAttachHeadersInterceptor(headers))
                .subscribeTaskEvents(request, received));
    }

    private NotificationServiceBlockingStub publisher() {
        return NotificationServiceGrpc.newBlockingStub(channel).withDeadlineAfter(5, TimeUnit.SECONDS);
    }

    private static TaskEvent event(long projectId) {
        return TaskEvent.newBuilder()
                .setEventId(UUID.randomUUID().toString())
                .setType(TaskEventType.TASK_EVENT_TYPE_CREATED)
                .setTaskId(10)
                .setProjectId(projectId)
                .build();
    }

    private static final class Received implements StreamObserver<TaskEvent> {
        final List<TaskEvent> events = new CopyOnWriteArrayList<>();

        @Override
        public void onNext(TaskEvent event) {
            events.add(event);
        }

        @Override
        public void onError(Throwable t) {}

        @Override
        public void onCompleted() {}
    }
}
