package com.framora.service;

import com.framora.domain.Approval;
import com.framora.domain.ChangeStatus;
import com.framora.domain.NotificationType;
import com.framora.domain.PaymentStatus;
import com.framora.domain.Project;
import com.framora.domain.ProjectStatus;
import com.framora.domain.VideoStatus;
import com.framora.domain.VideoVersion;
import com.framora.repository.ApprovalRepository;
import com.framora.repository.ChangeRequestRepository;
import com.framora.repository.PaymentRepository;
import com.framora.repository.VideoVersionRepository;
import com.framora.security.AccessGuard;
import com.framora.security.FramoraPrincipal;
import com.framora.web.dto.Dtos.ApprovalResponse;
import com.framora.web.error.ApiException;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** FR-19 and FR-20: final approval, permanent approval record and version lock. */
@Service
@RequiredArgsConstructor
public class ApprovalService {

    private final ApprovalRepository approvals;
    private final VideoVersionRepository versions;
    private final ChangeRequestRepository changeRequests;
    private final PaymentRepository payments;
    private final AccessGuard guard;
    private final NotificationService notifications;
    private final RealtimeService realtime;

    /**
     * The client approves the newest ready version as final. The approval (who, which version, when) is
     * saved permanently and the version is locked. {@code confirm} must be true: the frontend asks the
     * client to confirm first (section 3.9).
     */
    @Transactional
    public ApprovalResponse approve(FramoraPrincipal caller, Long projectId, Long versionId, boolean confirm) {
        Project project = guard.clientProject(caller, projectId);
        if (!confirm) {
            throw ApiException.badRequest("Please confirm that you want to approve this version as final.");
        }
        if (project.getStatus() == ProjectStatus.PAID || project.getStatus() == ProjectStatus.DELIVERED) {
            throw ApiException.conflict("This project has already been delivered.");
        }
        VideoVersion version = versions
                .findByIdAndProjectId(versionId, projectId)
                .orElseThrow(() -> ApiException.notFound("Video version not found."));
        if (version.getStatus() != VideoStatus.READY || version.isPurged()) {
            throw ApiException.conflict("This version is not ready for approval yet.");
        }
        int newestReady = versions.findByProjectIdOrderByVersionNumberAsc(projectId).stream()
                .filter(v -> v.getStatus() != VideoStatus.FAILED)
                .mapToInt(VideoVersion::getVersionNumber)
                .max()
                .orElse(0);
        if (version.getVersionNumber() != newestReady) {
            throw ApiException.conflict("Only the newest version can be approved as final.");
        }
        if (approvals.existsByVersionId(versionId)) {
            throw ApiException.conflict(
                    "This version was already approved. Ask the editor for a new version if more changes are needed.");
        }

        Approval approval = new Approval();
        approval.setProject(project);
        approval.setVersion(version);
        approval.setVersionNumber(version.getVersionNumber());
        approval.setApproverName(project.getClientName());
        approvals.save(approval);

        version.setLocked(true);
        boolean alreadyPaid = payments.existsByProjectIdAndStatus(projectId, PaymentStatus.PAID);
        project.setStatus(alreadyPaid ? ProjectStatus.PAID : ProjectStatus.APPROVED);

        notifications.notifyEditor(
                project,
                NotificationType.VERSION_APPROVED,
                project.getClientName() + " approved version " + version.getVersionNumber() + " as final.",
                approval.getId());

        ApprovalResponse response = toResponse(approval, openChangeRequests(versionId));
        realtime.publish(projectId, "version.approved", response);
        return response;
    }

    /** Full approval history, newest first. Old approvals stay listed even after a later change request. */
    @Transactional(readOnly = true)
    public List<ApprovalResponse> history(FramoraPrincipal caller, Long projectId) {
        guard.project(caller, projectId);
        return approvals.findByProjectIdOrderByApprovedAtDescIdDesc(projectId).stream()
                .map(a -> toResponse(a, openChangeRequests(a.getVersion().getId())))
                .toList();
    }

    private long openChangeRequests(Long versionId) {
        long open = 0;
        for (Object[] row : changeRequests.countByStatusForVersion(versionId)) {
            if (row[0] != ChangeStatus.RESOLVED) {
                open += ((Number) row[1]).longValue();
            }
        }
        return open;
    }

    private ApprovalResponse toResponse(Approval a, long openChangeRequests) {
        return new ApprovalResponse(
                a.getId(),
                a.getVersion().getId(),
                a.getVersionNumber(),
                a.getApproverName(),
                a.getApprovedAt(),
                openChangeRequests);
    }
}
