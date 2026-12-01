package com.huseyin.taskhub.project;

import com.huseyin.taskhub.common.NotFoundException;
import com.huseyin.taskhub.common.PageQuery;
import com.huseyin.taskhub.common.PageResponse;
import com.huseyin.taskhub.common.UnprocessableException;
import com.huseyin.taskhub.user.CurrentUser;
import com.huseyin.taskhub.user.UserService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class ProjectService {

    /** The id breaks ties, so a project never shows up on two pages. */
    private static final Sort NEWEST_FIRST = Sort.by(Sort.Direction.DESC, "createdAt", "id");

    private final ProjectRepository projects;
    private final ProjectAccess access;
    private final UserService userService;

    ProjectService(ProjectRepository projects, ProjectAccess access, UserService userService) {
        this.projects = projects;
        this.access = access;
        this.userService = userService;
    }

    @Transactional
    public ProjectResponse create(CreateProjectRequest request, CurrentUser user) {
        return ProjectResponse.from(projects.save(new Project(request.name(), request.description(), user.id())));
    }

    @Transactional(readOnly = true)
    public PageResponse<ProjectResponse> list(PageQuery query, CurrentUser user) {
        PageRequest page = query.toPageRequest(NEWEST_FIRST);
        Page<Project> found = user.isAdmin() ? projects.findAll(page) : projects.findByMember(user.id(), page);
        return PageResponse.from(found.map(ProjectResponse::from));
    }

    @Transactional(readOnly = true)
    public ProjectResponse get(Long projectId, CurrentUser user) {
        return ProjectResponse.from(access.requireMember(projectId, user));
    }

    @Transactional
    public ProjectResponse update(Long projectId, UpdateProjectRequest request, CurrentUser user) {
        Project project = access.requireOwnerOrAdmin(projectId, user);
        project.update(request.name(), request.description());
        return ProjectResponse.from(project);
    }

    @Transactional
    public void delete(Long projectId, CurrentUser user) {
        access.requireOwnerOrAdmin(projectId, user);
        projects.deleteProject(projectId);
    }

    @Transactional
    public void addMember(Long projectId, Long userId, CurrentUser user) {
        access.requireOwnerOrAdmin(projectId, user);
        if (!userService.exists(userId)) {
            throw new UnprocessableException("The user does not exist.");
        }
        projects.addMember(projectId, userId);
    }

    @Transactional
    public void removeMember(Long projectId, Long userId, CurrentUser user) {
        Project project = access.requireOwnerOrAdmin(projectId, user);
        if (project.isOwnedBy(userId)) {
            throw new UnprocessableException("The project owner cannot be removed.");
        }
        if (projects.removeMember(projectId, userId) == 0) {
            throw new NotFoundException("The user is not a member of this project.");
        }
    }
}
