package com.huseyin.taskhub.project;

import com.huseyin.taskhub.common.PageQuery;
import com.huseyin.taskhub.common.PageResponse;
import com.huseyin.taskhub.user.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import java.net.URI;
import org.springdoc.core.annotations.ParameterObject;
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

    @Operation(summary = "Create a project; the caller becomes its owner")
    @ApiResponse(responseCode = "201", useReturnTypeSchema = true)
    @PostMapping
    ResponseEntity<ProjectResponse> create(
            @Valid @RequestBody CreateProjectRequest request, @AuthenticationPrincipal Jwt jwt) {
        ProjectResponse created = projectService.create(request, CurrentUser.from(jwt));
        URI location = URI.create("/api/v1/projects/%d".formatted(created.id()));
        return ResponseEntity.created(location).body(created);
    }

    @Operation(summary = "List the projects the caller can access, newest first")
    @GetMapping
    PageResponse<ProjectResponse> list(@ParameterObject @Valid PageQuery query, @AuthenticationPrincipal Jwt jwt) {
        return projectService.list(query, CurrentUser.from(jwt));
    }

    @Operation(summary = "Get a project")
    @GetMapping("/{projectId}")
    ProjectResponse get(@PathVariable Long projectId, @AuthenticationPrincipal Jwt jwt) {
        return projectService.get(projectId, CurrentUser.from(jwt));
    }

    @Operation(summary = "Replace a project's name and description (owner or admin)")
    @PutMapping("/{projectId}")
    ProjectResponse update(
            @PathVariable Long projectId,
            @Valid @RequestBody UpdateProjectRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        return projectService.update(projectId, request, CurrentUser.from(jwt));
    }

    @Operation(summary = "Delete a project with its tasks (owner or admin)")
    @DeleteMapping("/{projectId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable Long projectId, @AuthenticationPrincipal Jwt jwt) {
        projectService.delete(projectId, CurrentUser.from(jwt));
    }

    @Operation(summary = "Add a member; does nothing if they already are one (owner or admin)")
    @PostMapping("/{projectId}/members")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void addMember(
            @PathVariable Long projectId,
            @Valid @RequestBody AddMemberRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        projectService.addMember(projectId, request.userId(), CurrentUser.from(jwt));
    }

    @Operation(summary = "Remove a member and unassign their tasks (owner or admin)")
    @DeleteMapping("/{projectId}/members/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void removeMember(@PathVariable Long projectId, @PathVariable Long userId, @AuthenticationPrincipal Jwt jwt) {
        projectService.removeMember(projectId, userId, CurrentUser.from(jwt));
    }
}
