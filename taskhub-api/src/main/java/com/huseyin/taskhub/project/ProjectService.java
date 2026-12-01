package com.huseyin.taskhub.project;

import com.huseyin.taskhub.common.PageQuery;
import com.huseyin.taskhub.common.PageResponse;
import com.huseyin.taskhub.user.CurrentUser;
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

    ProjectService(ProjectRepository projects, ProjectAccess access) {
        this.projects = projects;
        this.access = access;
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
}
