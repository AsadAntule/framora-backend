package com.framora.service;

import com.framora.domain.VideoStatus;
import com.framora.domain.VideoVersion;
import com.framora.repository.ApprovalRepository;
import com.framora.web.dto.Dtos.VersionResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Builds {@link VersionResponse} objects. Call it inside a transaction. */
@Component
@RequiredArgsConstructor
public class VideoMapper {

    private final ApprovalRepository approvals;

    public VersionResponse toResponse(VideoVersion v) {
        Long projectId = v.getProject().getId();
        boolean ready = v.getStatus() == VideoStatus.READY && !v.isPurged() && v.getPreviewKey() != null;
        String base = "/api/projects/" + projectId + "/versions/" + v.getId();
        return new VersionResponse(
                v.getId(),
                v.getVersionNumber(),
                v.getOriginalFilename(),
                v.getSizeBytes(),
                v.getStatus(),
                v.getFailureReason(),
                v.isLocked(),
                approvals.existsByVersionId(v.getId()),
                ready ? base + "/preview" : null,
                ready && v.getThumbnailKey() != null ? base + "/thumbnail" : null,
                v.getCreatedAt());
    }
}
