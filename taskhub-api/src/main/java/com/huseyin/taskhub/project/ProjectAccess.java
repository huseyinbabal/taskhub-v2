package com.huseyin.taskhub.project;

import com.huseyin.taskhub.common.ForbiddenException;
import com.huseyin.taskhub.common.NotFoundException;
import com.huseyin.taskhub.user.CurrentUser;
import org.springframework.stereotype.Component;

/**
 * The one place that decides who may do what with a project. A missing project is 404 and an existing one without
 * access is 403 (SPEC § Session 2, Security rules).
 */
@Component
public class ProjectAccess {

    private final ProjectRepository projects;

    ProjectAccess(ProjectRepository projects) {
        this.projects = projects;
    }

    /** Members (the owner is one) and admins. */
    public void requireMember(Long projectId, CurrentUser user) {
        getForMember(projectId, user);
    }

    Project getForMember(Long projectId, CurrentUser user) {
        Project project = find(projectId);
        if (!user.isAdmin() && !projects.isMember(projectId, user.id())) {
            throw new ForbiddenException("You are not a member of this project.");
        }
        return project;
    }

    Project requireOwnerOrAdmin(Long projectId, CurrentUser user) {
        Project project = find(projectId);
        if (!user.isAdmin() && !project.isOwnedBy(user.id())) {
            throw new ForbiddenException("Only the project owner can do this.");
        }
        return project;
    }

    private Project find(Long projectId) {
        return projects.findById(projectId).orElseThrow(() -> new NotFoundException("Project not found."));
    }
}
