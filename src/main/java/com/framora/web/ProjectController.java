package com.framora.web;

import com.framora.security.FramoraPrincipal;
import com.framora.service.DashboardService;
import com.framora.service.ProjectService;
import com.framora.service.ReviewLinkService;
import com.framora.web.dto.Dtos.CreateProjectRequest;
import com.framora.web.dto.Dtos.DashboardResponse;
import com.framora.web.dto.Dtos.MediaTokenResponse;
import com.framora.web.dto.Dtos.OverviewItem;
import com.framora.web.dto.Dtos.ProjectResponse;
import com.framora.web.dto.Dtos.ReviewLinkRequest;
import com.framora.web.dto.Dtos.ReviewLinkResponse;
import com.framora.web.dto.Dtos.UpdateProjectRequest;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** FR-3 (projects), FR-6 and FR-7 (review link), FR-24 (dashboard). */
@RestController
@RequestMapping("/api/projects")
@RequiredArgsConstructor
public class ProjectController {

    private final ProjectService projects;
    private final ReviewLinkService reviewLinks;
    private final DashboardService dashboard;

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ProjectResponse create(
            @AuthenticationPrincipal FramoraPrincipal caller, @Valid @RequestBody CreateProjectRequest request) {
        return projects.create(caller, request);
    }

    @GetMapping
    public List<ProjectResponse> list(@AuthenticationPrincipal FramoraPrincipal caller) {
        return projects.list(caller);
    }

    /** One line per project with pending changes, deadline and remaining revision rounds. */
    @GetMapping("/overview")
    public List<OverviewItem> overview(@AuthenticationPrincipal FramoraPrincipal caller) {
        return dashboard.overview(caller);
    }

    /** Editors and clients (with their review token) can read the project. */
    @GetMapping("/{projectId}")
    public ProjectResponse get(@AuthenticationPrincipal FramoraPrincipal caller, @PathVariable Long projectId) {
        return projects.get(caller, projectId);
    }

    @PatchMapping("/{projectId}")
    public ProjectResponse update(
            @AuthenticationPrincipal FramoraPrincipal caller,
            @PathVariable Long projectId,
            @Valid @RequestBody UpdateProjectRequest request) {
        return projects.update(caller, projectId, request);
    }

    /** Needs {@code ?confirm=true}: deleting removes comments, chats and versions (SRS 5.2). */
    @DeleteMapping("/{projectId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(
            @AuthenticationPrincipal FramoraPrincipal caller,
            @PathVariable Long projectId,
            @RequestParam(defaultValue = "false") boolean confirm) {
        projects.delete(caller, projectId, confirm);
    }

    @GetMapping("/{projectId}/dashboard")
    public DashboardResponse dashboard(@AuthenticationPrincipal FramoraPrincipal caller, @PathVariable Long projectId) {
        return dashboard.project(caller, projectId);
    }

    /** Token for the editor's video and attachment URLs ({@code ?mediaToken=}). */
    @GetMapping("/{projectId}/media-token")
    public MediaTokenResponse mediaToken(@AuthenticationPrincipal FramoraPrincipal caller, @PathVariable Long projectId) {
        return projects.mediaToken(caller, projectId);
    }

    // ------------------------------------------------------------------ review link

    /** Creates a new link. An older link of the project stops working. Body is optional: {"expiresAt": "..."}. */
    @PostMapping("/{projectId}/review-link")
    @ResponseStatus(HttpStatus.CREATED)
    public ReviewLinkResponse createLink(
            @AuthenticationPrincipal FramoraPrincipal caller,
            @PathVariable Long projectId,
            @RequestBody(required = false) ReviewLinkRequest request) {
        return reviewLinks.generate(caller, projectId, request == null ? null : request.expiresAt());
    }

    @GetMapping("/{projectId}/review-link")
    public ReviewLinkResponse getLink(@AuthenticationPrincipal FramoraPrincipal caller, @PathVariable Long projectId) {
        return reviewLinks.get(caller, projectId);
    }

    /** Sets or clears the expiry date of the current link. */
    @PatchMapping("/{projectId}/review-link")
    public ReviewLinkResponse updateLink(
            @AuthenticationPrincipal FramoraPrincipal caller,
            @PathVariable Long projectId,
            @RequestBody ReviewLinkRequest request) {
        return reviewLinks.updateExpiry(caller, projectId, request.expiresAt());
    }

    /** Revokes the link at any time. */
    @DeleteMapping("/{projectId}/review-link")
    public ReviewLinkResponse revokeLink(@AuthenticationPrincipal FramoraPrincipal caller, @PathVariable Long projectId) {
        return reviewLinks.revoke(caller, projectId);
    }
}
