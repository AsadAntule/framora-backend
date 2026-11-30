package com.framora.service;

import com.framora.config.AppProperties;
import com.framora.domain.ChangeStatus;
import com.framora.domain.NotificationType;
import com.framora.domain.Project;
import com.framora.domain.ProjectStatus;
import com.framora.domain.VideoStatus;
import com.framora.domain.VideoVersion;
import com.framora.repository.ChangeRequestRepository;
import com.framora.repository.ProjectRepository;
import com.framora.repository.VideoVersionRepository;
import com.framora.security.AccessGuard;
import com.framora.security.FramoraPrincipal;
import com.framora.storage.StorageService;
import com.framora.util.FileNames;
import com.framora.web.dto.Dtos.RevisionSummary;
import com.framora.web.dto.Dtos.VersionResponse;
import com.framora.web.error.ApiException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

/** FR-4, FR-5, FR-16, FR-17: video upload, versions and revision summaries. */
@Slf4j
@Service
@RequiredArgsConstructor
public class VideoService {

    /** Accepted video formats (SRS 2.7). The type is derived from the extension, not trusted from the browser. */
    private static final Map<String, String> VIDEO_TYPES = Map.of(
            "mp4", "video/mp4",
            "mov", "video/quicktime",
            "m4v", "video/x-m4v",
            "webm", "video/webm",
            "mkv", "video/x-matroska",
            "avi", "video/x-msvideo");

    private final ProjectRepository projects;
    private final VideoVersionRepository versions;
    private final ChangeRequestRepository changeRequests;
    private final AccessGuard guard;
    private final StorageService storage;
    private final VideoMapper mapper;
    private final VideoProcessor processor;
    private final RealtimeService realtime;
    private final AppProperties props;
    private final PlatformTransactionManager txManager;

    // ------------------------------------------------------------------ upload

    /**
     * Stores the file as the next version of the project (version 1 for a new project) and starts the
     * preview in the background. An existing video is never overwritten (SRS 5.2).
     */
    public VersionResponse upload(FramoraPrincipal caller, Long projectId, MultipartFile file) {
        guard.requireEditor(caller);
        if (file == null || file.isEmpty()) {
            throw ApiException.badRequest("Please choose a video file to upload.");
        }
        if (file.getSize() > props.limits().maxVideoBytes()) {
            throw ApiException.payloadTooLarge("The video is larger than 2 GB. Please upload a smaller file.");
        }
        String filename = FileNames.safe(file.getOriginalFilename());
        String extension = FileNames.extension(filename);
        String contentType = VIDEO_TYPES.get(extension);
        if (contentType == null) {
            throw ApiException.badRequest("This video format is not supported. Please upload an MP4 or MOV file.");
        }

        Reserved reserved = tx().execute(s -> reserve(caller, projectId, filename, contentType, file.getSize()));

        Path temp = null;
        try {
            temp = Files.createTempFile("framora-upload-", "." + extension);
            file.transferTo(temp);
            storage.putFile(reserved.originalKey(), temp, contentType);
        } catch (IOException | RuntimeException e) {
            log.error("Could not store upload for project {}", projectId, e);
            discard(reserved);
            deleteQuietly(temp);
            throw ApiException.internal("Upload failed. Please check your connection and try again.");
        }

        try {
            processor.process(reserved.versionId(), temp);
        } catch (org.springframework.core.task.TaskRejectedException e) {
            log.error("Video processing queue is full", e);
            discard(reserved);
            deleteQuietly(temp);
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "The server is busy processing other videos. Please try again in a few minutes.");
        }

        VersionResponse response = tx().execute(s ->
                mapper.toResponse(versions.findById(reserved.versionId()).orElseThrow()));
        realtime.publishToEditor(projectId, "version.updated", response);
        return response;
    }

    /** Short transaction: lock the project row, hand out the next version number, create the row. */
    private Reserved reserve(FramoraPrincipal caller, Long projectId, String filename, String contentType, long size) {
        guard.editorProject(caller, projectId);
        Project project = projects
                .findByIdForUpdate(projectId)
                .orElseThrow(() -> ApiException.notFound("Project not found."));
        if (project.getStatus() == ProjectStatus.PAID || project.getStatus() == ProjectStatus.DELIVERED) {
            throw ApiException.conflict("This project has already been paid and delivered. Please start a new project.");
        }
        int next = versions.maxVersion(projectId) + 1;
        if (next > 1 && props.revisions().enforceLimit()) {
            long existing = versions.countByProjectIdAndStatusNot(projectId, VideoStatus.FAILED);
            if (existing - 1 >= project.getIncludedRevisions()) {
                throw ApiException.conflict("All included revision rounds have been used for this project.");
            }
        }
        String prefix = "projects/%d/versions/%d/".formatted(projectId, next);
        VideoVersion version = new VideoVersion();
        version.setProject(project);
        version.setVersionNumber(next);
        version.setOriginalFilename(filename);
        version.setContentType(contentType);
        version.setSizeBytes(size);
        version.setOriginalKey(prefix + "original/" + filename);
        version.setStatus(VideoStatus.PROCESSING);
        versions.save(version);

        // A new version means the earlier approval no longer covers the newest work.
        if (project.getStatus() == ProjectStatus.APPROVED) {
            project.setStatus(ProjectStatus.IN_REVIEW);
        }
        return new Reserved(version.getId(), version.getOriginalKey(), prefix);
    }

    /** Removes a version row whose file could not be stored. */
    private void discard(Reserved reserved) {
        try {
            tx().executeWithoutResult(s -> versions.deleteById(reserved.versionId()));
        } catch (RuntimeException e) {
            log.error("Could not remove version {} after a failed upload", reserved.versionId(), e);
        }
        storage.deletePrefix(reserved.prefix());
    }

    // ------------------------------------------------------------------ reading

    @Transactional(readOnly = true)
    public List<VersionResponse> list(FramoraPrincipal caller, Long projectId) {
        guard.project(caller, projectId);
        return versions.findByProjectIdOrderByVersionNumberAsc(projectId).stream()
                .filter(v -> caller.isEditor() || v.getStatus() == VideoStatus.READY)
                .map(mapper::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public VersionResponse get(FramoraPrincipal caller, Long projectId, Long versionId) {
        return mapper.toResponse(requireVersion(caller, projectId, versionId));
    }

    /** Preview copy for streaming. Editors and clients of the project may play it. */
    @Transactional(readOnly = true)
    public FileTarget preview(FramoraPrincipal caller, Long projectId, Long versionId) {
        VideoVersion v = requireVersion(caller, projectId, versionId);
        if (v.isPurged() || v.getStatus() != VideoStatus.READY || v.getPreviewKey() == null) {
            throw ApiException.notFound("The video is not ready yet.");
        }
        return new FileTarget(v.getPreviewKey(), "v" + v.getVersionNumber() + "-preview.mp4", v.getPreviewContentType());
    }

    @Transactional(readOnly = true)
    public FileTarget thumbnail(FramoraPrincipal caller, Long projectId, Long versionId) {
        VideoVersion v = requireVersion(caller, projectId, versionId);
        if (v.isPurged() || v.getThumbnailKey() == null) {
            throw ApiException.notFound("No thumbnail available.");
        }
        return new FileTarget(v.getThumbnailKey(), "v" + v.getVersionNumber() + "-thumbnail.jpg", "image/jpeg");
    }

    /** The untouched original. Editors only: clients get it through the paid download. */
    @Transactional(readOnly = true)
    public FileTarget original(FramoraPrincipal caller, Long projectId, Long versionId) {
        guard.editorProject(caller, projectId);
        VideoVersion v = requireVersion(caller, projectId, versionId);
        if (v.isPurged() || v.getOriginalKey() == null) {
            throw ApiException.notFound("The original file is no longer available.");
        }
        return new FileTarget(v.getOriginalKey(), v.getOriginalFilename(), v.getContentType());
    }

    // ------------------------------------------------------------------ revision summary (section 3.8)

    @Transactional(readOnly = true)
    public List<RevisionSummary> summaries(FramoraPrincipal caller, Long projectId) {
        guard.project(caller, projectId);
        return versions.findByProjectIdOrderByVersionNumberAsc(projectId).stream()
                .filter(v -> caller.isEditor() || v.getStatus() == VideoStatus.READY)
                .map(this::summarize)
                .toList();
    }

    @Transactional(readOnly = true)
    public RevisionSummary summary(FramoraPrincipal caller, Long projectId, Long versionId) {
        return summarize(requireVersion(caller, projectId, versionId));
    }

    private RevisionSummary summarize(VideoVersion v) {
        Map<ChangeStatus, Long> counts = new EnumMap<>(ChangeStatus.class);
        for (Object[] row : changeRequests.countByStatusForVersion(v.getId())) {
            counts.put((ChangeStatus) row[0], ((Number) row[1]).longValue());
        }
        long open = counts.getOrDefault(ChangeStatus.OPEN, 0L);
        long inProgress = counts.getOrDefault(ChangeStatus.IN_PROGRESS, 0L);
        long awaiting = counts.getOrDefault(ChangeStatus.AWAITING_CLIENT_CLARIFICATION, 0L);
        long resolved = counts.getOrDefault(ChangeStatus.RESOLVED, 0L);
        return new RevisionSummary(
                v.getId(), v.getVersionNumber(), open, inProgress, awaiting, resolved, open + inProgress + awaiting + resolved);
    }

    // ------------------------------------------------------------------ cleanup

    /** Lets the editor remove a version whose preview failed, so a fresh upload can take its place. */
    @Transactional
    public void deleteFailed(FramoraPrincipal caller, Long projectId, Long versionId) {
        guard.editorProject(caller, projectId);
        VideoVersion v = requireVersion(caller, projectId, versionId);
        if (v.getStatus() != VideoStatus.FAILED) {
            throw ApiException.conflict("Only versions that failed to process can be removed.");
        }
        versions.delete(v);
        String prefix = "projects/%d/versions/%d/".formatted(projectId, v.getVersionNumber());
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                storage.deletePrefix(prefix);
            }
        });
    }

    // ------------------------------------------------------------------ helpers

    /** The version of this project. Clients only see versions that are ready. */
    public VideoVersion requireVersion(FramoraPrincipal caller, Long projectId, Long versionId) {
        guard.project(caller, projectId);
        VideoVersion v = versions
                .findByIdAndProjectId(versionId, projectId)
                .orElseThrow(() -> ApiException.notFound("Video version not found."));
        if (caller.isClient() && v.getStatus() != VideoStatus.READY) {
            throw ApiException.notFound("Video version not found.");
        }
        return v;
    }

    private void deleteQuietly(Path file) {
        if (file == null) {
            return;
        }
        try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            log.warn("Could not delete temp file {}", file);
        }
    }

    private TransactionTemplate tx() {
        return new TransactionTemplate(txManager);
    }

    private record Reserved(Long versionId, String originalKey, String prefix) {}
}
