package com.framora.web;

import com.framora.security.FramoraPrincipal;
import com.framora.service.VideoService;
import com.framora.web.dto.Dtos.RevisionSummary;
import com.framora.web.dto.Dtos.VersionResponse;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** FR-4, FR-5, FR-16, FR-17: video versions, previews and revision summaries. */
@RestController
@RequestMapping("/api/projects/{projectId}/versions")
@RequiredArgsConstructor
public class VersionController {

    private final VideoService videos;
    private final FileResponder files;

    /** Upload as multipart form data with the field name {@code file}. The first upload becomes version 1. */
    @PostMapping(consumes = "multipart/form-data")
    @ResponseStatus(HttpStatus.CREATED)
    public VersionResponse upload(
            @AuthenticationPrincipal FramoraPrincipal caller,
            @PathVariable Long projectId,
            @RequestParam("file") MultipartFile file) {
        return videos.upload(caller, projectId, file);
    }

    @GetMapping
    public List<VersionResponse> list(@AuthenticationPrincipal FramoraPrincipal caller, @PathVariable Long projectId) {
        return videos.list(caller, projectId);
    }

    /** Change request counts for every version, for example 7 resolved, 2 in progress, 1 awaiting clarification. */
    @GetMapping("/summary")
    public List<RevisionSummary> summaries(@AuthenticationPrincipal FramoraPrincipal caller, @PathVariable Long projectId) {
        return videos.summaries(caller, projectId);
    }

    @GetMapping("/{versionId}")
    public VersionResponse get(
            @AuthenticationPrincipal FramoraPrincipal caller, @PathVariable Long projectId, @PathVariable Long versionId) {
        return videos.get(caller, projectId, versionId);
    }

    @GetMapping("/{versionId}/summary")
    public RevisionSummary summary(
            @AuthenticationPrincipal FramoraPrincipal caller, @PathVariable Long projectId, @PathVariable Long versionId) {
        return videos.summary(caller, projectId, versionId);
    }

    /** Streams the preview copy. Supports range requests. */
    @GetMapping("/{versionId}/preview")
    public ResponseEntity<?> preview(
            @AuthenticationPrincipal FramoraPrincipal caller, @PathVariable Long projectId, @PathVariable Long versionId) {
        return files.serve(videos.preview(caller, projectId, versionId), false);
    }

    @GetMapping("/{versionId}/thumbnail")
    public ResponseEntity<?> thumbnail(
            @AuthenticationPrincipal FramoraPrincipal caller, @PathVariable Long projectId, @PathVariable Long versionId) {
        return files.serve(videos.thumbnail(caller, projectId, versionId), false);
    }

    /** The untouched original, for the editor. */
    @GetMapping("/{versionId}/original")
    public ResponseEntity<?> original(
            @AuthenticationPrincipal FramoraPrincipal caller, @PathVariable Long projectId, @PathVariable Long versionId) {
        return files.serve(videos.original(caller, projectId, versionId), true);
    }

    /** Removes a version that failed to process. */
    @DeleteMapping("/{versionId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteFailed(
            @AuthenticationPrincipal FramoraPrincipal caller, @PathVariable Long projectId, @PathVariable Long versionId) {
        videos.deleteFailed(caller, projectId, versionId);
    }
}
