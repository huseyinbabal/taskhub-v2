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

    /** Members (the owner is one) and admins. Runs a single query, because it guards every task request. */
    public void requireMember(Long projectId, CurrentUser user) {
        boolean isMember = projects.findMembership(projectId, user.id())
                .orElseThrow(() -> new NotFoundException("Project not found."));
        if (!isMember && !user.isAdmin()) {
            throw new ForbiddenException("You are not a member of this project.");
        }
    }

    Project getForMember(Long projectId, CurrentUser user) {
        requireMember(projectId, user);
        return find(projectId);
    }

    Project requireOwnerOrAdmin(Long projectId, CurrentUser user) {
        Project project = find(projectId);
        if (!user.isAdmin() && !project.isOwnedBy(user.id())) {
            throw new ForbiddenException("Only the project owner can do this.");
        }
        return project;
    }

    public boolean isOwnerOrAdmin(Long projectId, CurrentUser user) {
        return user.isAdmin() || find(projectId).isOwnedBy(user.id());
    }

    private Project find(Long projectId) {
        return projects.findById(projectId).orElseThrow(() -> new NotFoundException("Project not found."));
    }
}
