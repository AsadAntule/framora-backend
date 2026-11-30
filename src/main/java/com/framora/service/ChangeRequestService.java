package com.framora.service;

import com.framora.domain.ActorType;
import com.framora.domain.ChangeRequest;
import com.framora.domain.ChangeStatus;
import com.framora.domain.Comment;
import com.framora.domain.NotificationType;
import com.framora.domain.Project;
import com.framora.domain.ProjectStatus;
import com.framora.domain.VideoStatus;
import com.framora.domain.VideoVersion;
import com.framora.repository.ChangeRequestRepository;
import com.framora.repository.CommentRepository;
import com.framora.repository.VideoVersionRepository;
import com.framora.security.AccessGuard;
import com.framora.security.FramoraPrincipal;
import com.framora.util.TextSanitizer;
import com.framora.util.TimeFormat;
import com.framora.web.dto.Dtos.ChangeRequestResponse;
import com.framora.web.dto.Dtos.ReopenRequest;
import com.framora.web.dto.Dtos.RevisionRequestResponse;
import com.framora.web.error.ApiException;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** FR-14, FR-15, FR-18: formal change requests, their status and reopening. */
@Service
@RequiredArgsConstructor
public class ChangeRequestService {

    private final ChangeRequestRepository changeRequests;
    private final CommentRepository comments;
    private final VideoVersionRepository versions;
    private final AccessGuard guard;
    private final NotificationService notifications;
    private final RealtimeService realtime;

    /** FR-14: the client turns a comment into a change request with status Open. */
    @Transactional
    public ChangeRequestResponse create(FramoraPrincipal caller, Long projectId, Long commentId) {
        Project project = guard.clientProject(caller, projectId);
        assertOpenForChanges(project);
        Comment comment = comments
                .findByIdAndProjectId(commentId, projectId)
                .orElseThrow(() -> ApiException.notFound("Comment not found."));
        if (comment.getParent() != null) {
            throw ApiException.badRequest("Please mark the first comment of the thread as the change request.");
        }
        if (changeRequests.findByCommentId(commentId).isPresent()) {
            throw ApiException.conflict("This comment is already a change request.");
        }

        ChangeRequest request = new ChangeRequest();
        request.setProject(project);
        request.setComment(comment);
        request.setStatus(ChangeStatus.OPEN);
        changeRequests.save(request);

        backToReview(project);
        notifications.notifyEditor(
                project,
                NotificationType.CHANGE_REQUEST_CREATED,
                "New change request at " + TimeFormat.timestamp(comment.getTimestampMs()),
                request.getId());

        ChangeRequestResponse response = toResponse(request);
        realtime.publish(projectId, "changeRequest.created", response);
        return response;
    }

    /** FR-15: the editor moves a change request through Open, In Progress, Awaiting Clarification, Resolved. */
    @Transactional
    public ChangeRequestResponse updateStatus(
            FramoraPrincipal caller, Long projectId, Long requestId, ChangeStatus status) {
        Project project = guard.editorProject(caller, projectId);
        ChangeRequest request = require(projectId, requestId);
        if (request.getStatus() == ChangeStatus.RESOLVED) {
            throw ApiException.conflict("This change request is resolved. Only the client can reopen it.");
        }
        if (request.getStatus() == status) {
            return toResponse(request);
        }
        request.setStatus(status);
        request.setResolvedAt(status == ChangeStatus.RESOLVED ? Instant.now() : null);

        Long timestamp = request.getComment().getTimestampMs();
        notifications.notifyClient(
                project,
                NotificationType.CHANGE_REQUEST_STATUS,
                "Your change at " + TimeFormat.timestamp(timestamp) + " is now: " + label(status),
                request.getId());

        ChangeRequestResponse response = toResponse(request);
        realtime.publish(projectId, "changeRequest.updated", response);
        return response;
    }

    /**
     * FR-18: the client reopens a resolved request. This never changes the old item: a new open item is
     * created on the same version and timestamp and linked to the original.
     */
    @Transactional
    public ChangeRequestResponse reopen(FramoraPrincipal caller, Long projectId, Long requestId, ReopenRequest body) {
        Project project = guard.clientProject(caller, projectId);
        assertOpenForChanges(project);
        ChangeRequest original = require(projectId, requestId);
        if (original.getStatus() != ChangeStatus.RESOLVED) {
            throw ApiException.conflict("Only a resolved change request can be reopened.");
        }
        if (changeRequests.existsByReopenedFromIdAndStatusNot(original.getId(), ChangeStatus.RESOLVED)) {
            throw ApiException.conflict("This change request has already been reopened.");
        }
        String reason = TextSanitizer.cleanOrEmpty(body.reason());
        if (reason.isBlank()) {
            throw ApiException.badRequest("Please tell the editor why you are reopening this change.");
        }

        Comment base = original.getComment();
        Comment comment = new Comment();
        comment.setProject(project);
        comment.setVersion(base.getVersion());
        comment.setAuthorType(caller.type());
        comment.setAuthorName(caller.displayName());
        comment.setText("Reopened: " + reason);
        comment.setTimestampMs(base.getTimestampMs());
        comments.save(comment);

        ChangeRequest reopened = new ChangeRequest();
        reopened.setProject(project);
        reopened.setComment(comment);
        reopened.setReopenedFrom(original);
        reopened.setStatus(ChangeStatus.OPEN);
        changeRequests.save(reopened);

        backToReview(project);
        notifications.notifyEditor(
                project,
                NotificationType.CHANGE_REQUEST_REOPENED,
                "A change at " + TimeFormat.timestamp(base.getTimestampMs()) + " was reopened",
                reopened.getId());

        ChangeRequestResponse response = toResponse(reopened);
        realtime.publish(projectId, "changeRequest.created", response);
        return response;
    }

    /**
     * Client formally submits a revision request for the newest ready version: turns any unmarked client
     * comments on that version into Open change requests, optionally attaches a revision note, and notifies the editor.
     */
    @Transactional
    public RevisionRequestResponse requestRevisions(
            FramoraPrincipal caller, Long projectId, Long versionId, String rawNote) {
        Project project = guard.clientProject(caller, projectId);
        assertOpenForChanges(project);
        VideoVersion version = versions
                .findByIdAndProjectId(versionId, projectId)
                .orElseThrow(() -> ApiException.notFound("Video version not found."));
        if (version.getStatus() != VideoStatus.READY || version.isPurged()) {
            throw ApiException.conflict("This version is not ready for review yet.");
        }

        String note = TextSanitizer.cleanOrEmpty(rawNote);
        if (!note.isBlank()) {
            Comment comment = new Comment();
            comment.setProject(project);
            comment.setVersion(version);
            comment.setAuthorType(caller.type());
            comment.setAuthorUserId(caller.userId());
            comment.setAuthorName(caller.displayName());
            comment.setText(note);
            comment.setTimestampMs(0L);
            comments.save(comment);
        }

        List<Comment> tops = comments.findByVersionIdAndParentIsNullOrderByTimestampMsAscIdAsc(versionId);
        for (Comment c : tops) {
            if (c.getAuthorType() == ActorType.CLIENT && changeRequests.findByCommentId(c.getId()).isEmpty()) {
                ChangeRequest cr = new ChangeRequest();
                cr.setProject(project);
                cr.setComment(c);
                cr.setStatus(ChangeStatus.OPEN);
                changeRequests.save(cr);
            }
        }

        long active = changeRequests.findByProjectIdAndCommentVersionIdOrderByIdAsc(projectId, versionId).stream()
                .filter(cr -> cr.getStatus() != ChangeStatus.RESOLVED)
                .count();
        if (active == 0) {
            throw ApiException.badRequest(
                    "Please add at least one comment, drawing, voice note, or revision note describing what needs to change.");
        }

        backToReview(project);
        notifications.notifyEditor(
                project,
                NotificationType.CHANGE_REQUEST_CREATED,
                project.getClientName() + " requested revisions on V" + version.getVersionNumber() + " (" + active + " open items).",
                versionId);

        RevisionRequestResponse response = new RevisionRequestResponse(active);
        realtime.publish(projectId, "revisions.requested", response);
        realtime.publish(projectId, "changeRequest.created", response);
        return response;
    }

    @Transactional(readOnly = true)
    public List<ChangeRequestResponse> list(
            FramoraPrincipal caller, Long projectId, Long versionId, ChangeStatus status) {
        guard.project(caller, projectId);
        List<ChangeRequest> rows;
        if (versionId != null && status != null) {
            rows = changeRequests.findByProjectIdAndCommentVersionIdAndStatusOrderByIdAsc(projectId, versionId, status);
        } else if (versionId != null) {
            rows = changeRequests.findByProjectIdAndCommentVersionIdOrderByIdAsc(projectId, versionId);
        } else if (status != null) {
            rows = changeRequests.findByProjectIdAndStatusOrderByIdAsc(projectId, status);
        } else {
            rows = changeRequests.findByProjectIdOrderByIdAsc(projectId);
        }
        return rows.stream().map(this::toResponse).toList();
    }

    /** Builds the API object. Must be called inside a transaction (it touches lazy relations). */
    public ChangeRequestResponse toResponse(ChangeRequest request) {
        Comment comment = request.getComment();
        Long timestamp = comment.getTimestampMs();
        return new ChangeRequestResponse(
                request.getId(),
                comment.getId(),
                comment.getVersion().getId(),
                timestamp,
                timestamp == null ? null : TimeFormat.timestamp(timestamp),
                comment.getText(),
                request.getStatus(),
                request.getReopenedFrom() == null ? null : request.getReopenedFrom().getId(),
                request.getCreatedAt(),
                request.getResolvedAt());
    }

    // ------------------------------------------------------------------ helpers

    private ChangeRequest require(Long projectId, Long requestId) {
        return changeRequests
                .findByIdAndProjectId(requestId, projectId)
                .orElseThrow(() -> ApiException.notFound("Change request not found."));
    }

    /** After payment the work is delivered, so no further change requests are possible. */
    private void assertOpenForChanges(Project project) {
        if (project.getStatus() == ProjectStatus.PAID || project.getStatus() == ProjectStatus.DELIVERED) {
            throw ApiException.conflict("This project has already been delivered. Please start a new project for more changes.");
        }
    }

    /** A new change after approval means the approval no longer covers the work: the project is in review again. */
    private void backToReview(Project project) {
        if (project.getStatus() == ProjectStatus.APPROVED) {
            project.setStatus(ProjectStatus.IN_REVIEW);
        }
    }

    private String label(ChangeStatus status) {
        return switch (status) {
            case OPEN -> "Open";
            case IN_PROGRESS -> "In progress";
            case AWAITING_CLIENT_CLARIFICATION -> "Waiting for your clarification";
            case RESOLVED -> "Resolved";
        };
    }
}
