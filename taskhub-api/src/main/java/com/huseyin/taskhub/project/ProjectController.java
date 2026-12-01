package com.huseyin.taskhub.project;

import com.huseyin.taskhub.common.PageQuery;
import com.huseyin.taskhub.common.PageResponse;
import com.huseyin.taskhub.user.CurrentUser;
import jakarta.validation.Valid;
import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/projects")
class ProjectController {

    private final ProjectService projectService;

    ProjectController(ProjectService projectService) {
        this.projectService = projectService;
    }

    @PostMapping
    ResponseEntity<ProjectResponse> create(
            @Valid @RequestBody CreateProjectRequest request, @AuthenticationPrincipal Jwt jwt) {
        ProjectResponse created = projectService.create(request, CurrentUser.from(jwt));
        URI location = URI.create("/api/v1/projects/%d".formatted(created.id()));
        return ResponseEntity.created(location).body(created);
    }

    @GetMapping
    PageResponse<ProjectResponse> list(@Valid PageQuery query, @AuthenticationPrincipal Jwt jwt) {
        return projectService.list(query, CurrentUser.from(jwt));
    }

    @GetMapping("/{projectId}")
    ProjectResponse get(@PathVariable Long projectId, @AuthenticationPrincipal Jwt jwt) {
        return projectService.get(projectId, CurrentUser.from(jwt));
    }

    @PutMapping("/{projectId}")
    ProjectResponse update(
            @PathVariable Long projectId,
            @Valid @RequestBody UpdateProjectRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        return projectService.update(projectId, request, CurrentUser.from(jwt));
    }

    @DeleteMapping("/{projectId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable Long projectId, @AuthenticationPrincipal Jwt jwt) {
        projectService.delete(projectId, CurrentUser.from(jwt));
    }

    @PostMapping("/{projectId}/members")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void addMember(
            @PathVariable Long projectId,
            @Valid @RequestBody AddMemberRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        projectService.addMember(projectId, request.userId(), CurrentUser.from(jwt));
    }

    @DeleteMapping("/{projectId}/members/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void removeMember(@PathVariable Long projectId, @PathVariable Long userId, @AuthenticationPrincipal Jwt jwt) {
        projectService.removeMember(projectId, userId, CurrentUser.from(jwt));
    }
}
