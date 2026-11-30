package com.framora.security;

import com.framora.domain.Project;
import com.framora.repository.ProjectRepository;
import com.framora.web.error.ApiException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Central place for "may this caller touch this project?" (SRS 5.3).
 * An editor only sees their own projects, and a client only the project of their review link.
 * Administrators manage users, they have no access to project content.
 */
@Component
@RequiredArgsConstructor
public class AccessGuard {

    private final ProjectRepository projects;

    /** Returns the project when the caller may access it (editor owner or the client of that link). */
    public Project project(FramoraPrincipal caller, Long projectId) {
        if (caller.isClient()) {
            if (!projectId.equals(caller.projectId())) {
                throw ApiException.forbidden("This review link does not give access to that project.");
            }
            return projects
                    .findByIdAndDeletedAtIsNull(projectId)
                    .orElseThrow(() -> ApiException.notFound("Project not found."));
        }
        if (!caller.isEditor()) {
            throw ApiException.forbidden("You do not have permission to do that.");
        }
        if (caller.projectId() != null && !caller.projectId().equals(projectId)) {
            throw ApiException.notFound("Project not found."); // media token of another project
        }
        // Unknown id and "someone else's project" look the same on purpose.
        return projects
                .findByIdAndEditorIdAndDeletedAtIsNull(projectId, caller.userId())
                .orElseThrow(() -> ApiException.notFound("Project not found."));
    }

    public Project editorProject(FramoraPrincipal caller, Long projectId) {
        requireEditor(caller);
        return project(caller, projectId);
    }

    public Project clientProject(FramoraPrincipal caller, Long projectId) {
        requireClient(caller);
        return project(caller, projectId);
    }

    public void requireEditor(FramoraPrincipal caller) {
        if (!caller.isEditor()) {
            throw ApiException.forbidden("Only the editor can do that.");
        }
    }

    public void requireClient(FramoraPrincipal caller) {
        if (!caller.isClient()) {
            throw ApiException.forbidden("Only the client can do that.");
        }
    }

    /** Non-throwing variant for the WebSocket subscription check. */
    public boolean canAccess(FramoraPrincipal caller, Long projectId) {
        try {
            project(caller, projectId);
            return true;
        } catch (ApiException e) {
            return false;
        }
    }
}
