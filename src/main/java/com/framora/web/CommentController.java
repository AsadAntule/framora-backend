package com.framora.web;

import com.framora.domain.ChangeStatus;
import com.framora.security.FramoraPrincipal;
import com.framora.service.ChangeRequestService;
import com.framora.service.CommentService;
import com.framora.service.FileTarget;
import com.framora.web.dto.Dtos.ChangeRequestResponse;
import com.framora.web.dto.Dtos.CommentRequest;
import com.framora.web.dto.Dtos.CommentResponse;
import com.framora.web.dto.Dtos.ReopenRequest;
import com.framora.web.dto.Dtos.ReplyRequest;
import com.framora.web.dto.Dtos.RevisionRequestBody;
import com.framora.web.dto.Dtos.RevisionRequestResponse;
import com.framora.web.dto.Dtos.StatusUpdateRequest;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** FR-8, FR-9, FR-10 (comments) and FR-14, FR-15, FR-18 (change requests). */
@RestController
@RequestMapping("/api/projects/{projectId}")
@RequiredArgsConstructor
public class CommentController {

    private final CommentService comments;
    private final ChangeRequestService changeRequests;
    private final FileResponder files;

    @GetMapping("/versions/{versionId}/comments")
    public List<CommentResponse> list(
            @AuthenticationPrincipal FramoraPrincipal caller, @PathVariable Long projectId, @PathVariable Long versionId) {
        return comments.list(caller, projectId, versionId);
    }

    @PostMapping("/versions/{versionId}/comments")
    @ResponseStatus(HttpStatus.CREATED)
    public CommentResponse add(
            @AuthenticationPrincipal FramoraPrincipal caller,
            @PathVariable Long projectId,
            @PathVariable Long versionId,
            @Valid @RequestBody CommentRequest request) {
        return comments.add(caller, projectId, versionId, request);
    }

    @PostMapping(value = "/versions/{versionId}/comments/audio", consumes = "multipart/form-data")
    @ResponseStatus(HttpStatus.CREATED)
    public CommentResponse addAudio(
            @AuthenticationPrincipal FramoraPrincipal caller,
            @PathVariable Long projectId,
            @PathVariable Long versionId,
            @RequestParam("audio") MultipartFile audio,
            @RequestParam("timestampMs") Long timestampMs,
            @RequestParam(required = false) String text,
            @RequestParam(required = false) String drawingJson) {
        return comments.addAudio(caller, projectId, versionId, timestampMs, text, drawingJson, audio);
    }

    @PostMapping("/comments/{commentId}/replies")
    @ResponseStatus(HttpStatus.CREATED)
    public CommentResponse reply(
            @AuthenticationPrincipal FramoraPrincipal caller,
            @PathVariable Long projectId,
            @PathVariable Long commentId,
            @Valid @RequestBody ReplyRequest request) {
        return comments.reply(caller, projectId, commentId, request);
    }

    @PostMapping(value = "/comments/{commentId}/replies/audio", consumes = "multipart/form-data")
    @ResponseStatus(HttpStatus.CREATED)
    public CommentResponse replyAudio(
            @AuthenticationPrincipal FramoraPrincipal caller,
            @PathVariable Long projectId,
            @PathVariable Long commentId,
            @RequestParam("audio") MultipartFile audio,
            @RequestParam(required = false) String text) {
        return comments.replyAudio(caller, projectId, commentId, text, audio);
    }

    @GetMapping("/comments/{commentId}/audio")
    public ResponseEntity<?> audio(
            @AuthenticationPrincipal FramoraPrincipal caller, @PathVariable Long projectId, @PathVariable Long commentId) {
        FileTarget target = comments.audio(caller, projectId, commentId);
        return files.serve(target, false);
    }

    /** Client submits formal revision request on a ready version. */
    @PostMapping("/versions/{versionId}/request-revisions")
    public RevisionRequestResponse requestRevisions(
            @AuthenticationPrincipal FramoraPrincipal caller,
            @PathVariable Long projectId,
            @PathVariable Long versionId,
            @Valid @RequestBody(required = false) RevisionRequestBody body) {
        return changeRequests.requestRevisions(caller, projectId, versionId, body == null ? null : body.note());
    }

    // ------------------------------------------------------------------ change requests

    @GetMapping("/change-requests")
    public List<ChangeRequestResponse> listChangeRequests(
            @AuthenticationPrincipal FramoraPrincipal caller,
            @PathVariable Long projectId,
            @RequestParam(required = false) Long versionId,
            @RequestParam(required = false) ChangeStatus status) {
        return changeRequests.list(caller, projectId, versionId, status);
    }

    /** The client marks a comment as a change request (status Open). */
    @PostMapping("/comments/{commentId}/change-request")
    @ResponseStatus(HttpStatus.CREATED)
    public ChangeRequestResponse markAsChangeRequest(
            @AuthenticationPrincipal FramoraPrincipal caller, @PathVariable Long projectId, @PathVariable Long commentId) {
        return changeRequests.create(caller, projectId, commentId);
    }

    /** The editor sets Open, In Progress, Awaiting Client Clarification or Resolved. */
    @PatchMapping("/change-requests/{requestId}/status")
    public ChangeRequestResponse updateStatus(
            @AuthenticationPrincipal FramoraPrincipal caller,
            @PathVariable Long projectId,
            @PathVariable Long requestId,
            @Valid @RequestBody StatusUpdateRequest request) {
        return changeRequests.updateStatus(caller, projectId, requestId, request.status());
    }

    /** The client reopens a resolved change. A new open item linked to the original is created. */
    @PostMapping("/change-requests/{requestId}/reopen")
    @ResponseStatus(HttpStatus.CREATED)
    public ChangeRequestResponse reopen(
            @AuthenticationPrincipal FramoraPrincipal caller,
            @PathVariable Long projectId,
            @PathVariable Long requestId,
            @Valid @RequestBody ReopenRequest request) {
        return changeRequests.reopen(caller, projectId, requestId, request);
    }
}
