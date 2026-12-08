package com.huseyin.taskhub.notification.membership;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withResourceNotFound;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withUnauthorizedRequest;

import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import java.io.IOException;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/** The membership check against taskhub-api's REST contract (ADR 0003). */
class TaskApiProjectMembershipTest {

    private final RestClient.Builder builder = RestClient.builder().baseUrl("http://task-api");
    private final MockRestServiceServer taskApi =
            MockRestServiceServer.bindTo(builder).build();
    private final TaskApiProjectMembership membership = new TaskApiProjectMembership(builder.build());

    @Test
    void requestedProjectsAreCheckedOneByOneWithTheUsersToken() {
        taskApi.expect(requestTo("http://task-api/api/v1/projects/1"))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer user-token"))
                .andRespond(withSuccess("{\"id\":1}", MediaType.APPLICATION_JSON));
        taskApi.expect(requestTo("http://task-api/api/v1/projects/2"))
                .andExpect(header("Authorization", "Bearer user-token"))
                .andRespond(withSuccess("{\"id\":2}", MediaType.APPLICATION_JSON));

        Set<Long> allowed = membership.allowedProjects("user-token", new LinkedHashSet<>(List.of(1L, 2L)));

        assertThat(allowed).containsExactlyInAnyOrder(1L, 2L);
        taskApi.verify();
    }

    @Test
    void forbiddenProjectIsPermissionDenied() {
        taskApi.expect(requestTo("http://task-api/api/v1/projects/3")).andRespond(withStatus(HttpStatus.FORBIDDEN));

        assertStatus(() -> membership.allowedProjects("t", Set.of(3L)), Status.Code.PERMISSION_DENIED);
    }

    @Test
    void unknownProjectIsNotFound() {
        taskApi.expect(requestTo("http://task-api/api/v1/projects/9")).andRespond(withResourceNotFound());

        assertStatus(() -> membership.allowedProjects("t", Set.of(9L)), Status.Code.NOT_FOUND);
    }

    @Test
    void tokenRejectedByTaskApiIsUnauthenticated() {
        taskApi.expect(requestTo("http://task-api/api/v1/projects/1")).andRespond(withUnauthorizedRequest());

        assertStatus(() -> membership.allowedProjects("t", Set.of(1L)), Status.Code.UNAUTHENTICATED);
    }

    @Test
    void taskApiErrorsAndOutagesAreUnavailable() {
        taskApi.expect(requestTo("http://task-api/api/v1/projects/1")).andRespond(withServerError());
        assertStatus(() -> membership.allowedProjects("t", Set.of(1L)), Status.Code.UNAVAILABLE);

        taskApi.reset();
        taskApi.expect(requestTo("http://task-api/api/v1/projects/1")).andRespond(request -> {
            throw new IOException("connection refused");
        });
        assertStatus(() -> membership.allowedProjects("t", Set.of(1L)), Status.Code.UNAVAILABLE);
    }

    @Test
    void noRequestedProjectsMeansEveryProjectOfTheUserAcrossPages() {
        taskApi.expect(requestTo("http://task-api/api/v1/projects?page=0&size=100"))
                .andExpect(header("Authorization", "Bearer user-token"))
                .andRespond(withSuccess("""
                        {"content":[{"id":1,"name":"a"},{"id":2,"name":"b"}],
                         "page":0,"size":100,"totalElements":3,"totalPages":2}
                        """, MediaType.APPLICATION_JSON));
        taskApi.expect(requestTo("http://task-api/api/v1/projects?page=1&size=100"))
                .andRespond(withSuccess("""
                        {"content":[{"id":7,"name":"c"}],"page":1,"size":100,"totalElements":3,"totalPages":2}
                        """, MediaType.APPLICATION_JSON));

        assertThat(membership.allowedProjects("user-token", Set.of())).containsExactlyInAnyOrder(1L, 2L, 7L);
        taskApi.verify();
    }

    @Test
    void userWithoutProjectsGetsAnEmptySet() {
        taskApi.expect(requestTo("http://task-api/api/v1/projects?page=0&size=100"))
                .andRespond(withSuccess("""
                        {"content":[],"page":0,"size":100,"totalElements":0,"totalPages":0}
                        """, MediaType.APPLICATION_JSON));

        assertThat(membership.allowedProjects("t", Set.of())).isEmpty();
    }

    private static void assertStatus(Runnable call, Status.Code expected) {
        assertThatThrownBy(call::run)
                .isInstanceOfSatisfying(
                        StatusRuntimeException.class,
                        e -> assertThat(e.getStatus().getCode()).isEqualTo(expected));
    }
}
