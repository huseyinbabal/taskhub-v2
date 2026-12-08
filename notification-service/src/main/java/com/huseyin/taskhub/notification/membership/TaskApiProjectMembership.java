package com.huseyin.taskhub.notification.membership;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Asks taskhub-api with the subscriber's own token, so task-api's rules decide (members and admins see a project).
 * Requested projects are checked with {@code GET /api/v1/projects/{id}}; with none requested, every page of {@code GET
 * /api/v1/projects} is read.
 */
@Component
class TaskApiProjectMembership implements ProjectMembership {

    private static final int PAGE_SIZE = 100;

    private final RestClient taskApi;

    TaskApiProjectMembership(@Qualifier("taskApiRestClient") RestClient taskApi) {
        this.taskApi = taskApi;
    }

    @Override
    public Set<Long> allowedProjects(String bearerToken, Set<Long> requested) {
        try {
            if (requested.isEmpty()) {
                return allProjects(bearerToken);
            }
            for (Long projectId : requested) {
                taskApi.get()
                        .uri("/api/v1/projects/{id}", projectId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + bearerToken)
                        .exchange((request, response) -> {
                            if (!response.getStatusCode().is2xxSuccessful()) {
                                throw failure(response.getStatusCode(), projectId);
                            }
                            return null;
                        });
            }
            return Set.copyOf(requested);
        } catch (RestClientException e) {
            throw Status.UNAVAILABLE
                    .withDescription("project membership check failed")
                    .withCause(e)
                    .asRuntimeException();
        }
    }

    private Set<Long> allProjects(String bearerToken) {
        Set<Long> ids = new HashSet<>();
        int page = 0;
        ProjectPage current;
        do {
            int pageNumber = page;
            current = taskApi.get()
                    .uri(uri -> uri.path("/api/v1/projects")
                            .queryParam("page", pageNumber)
                            .queryParam("size", PAGE_SIZE)
                            .build())
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + bearerToken)
                    .exchange((request, response) -> {
                        if (!response.getStatusCode().is2xxSuccessful()) {
                            throw failure(response.getStatusCode(), null);
                        }
                        return response.bodyTo(ProjectPage.class);
                    });
            if (current == null) {
                break;
            }
            current.content().forEach(project -> ids.add(project.id()));
            page++;
        } while (page < current.totalPages());
        return ids;
    }

    private static StatusRuntimeException failure(HttpStatusCode status, Long projectId) {
        return switch (status.value()) {
            case 401 -> Status.UNAUTHENTICATED.withDescription("token rejected").asRuntimeException();
            case 403 ->
                Status.PERMISSION_DENIED
                        .withDescription("not a member of project " + projectId)
                        .asRuntimeException();
            case 404 ->
                Status.NOT_FOUND
                        .withDescription("project " + projectId + " not found")
                        .asRuntimeException();
            default ->
                Status.UNAVAILABLE
                        .withDescription("project membership check failed: HTTP " + status.value())
                        .asRuntimeException();
        };
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record ProjectPage(List<ProjectRef> content, int totalPages) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record ProjectRef(Long id) {}
}
