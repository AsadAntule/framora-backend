package com.framora.service;

import com.framora.domain.ActorType;
import com.framora.domain.ChangeStatus;
import com.framora.domain.Comment;
import com.framora.domain.PaymentStatus;
import com.framora.domain.Project;
import com.framora.domain.ProjectStatus;
import com.framora.domain.VideoStatus;
import com.framora.domain.VideoVersion;
import com.framora.repository.ChangeRequestRepository;
import com.framora.repository.CommentRepository;
import com.framora.repository.MessageRepository;
import com.framora.repository.PaymentRepository;
import com.framora.repository.ProjectRepository;
import com.framora.repository.VideoVersionRepository;
import com.framora.security.AccessGuard;
import com.framora.security.FramoraPrincipal;
import com.framora.util.TimeFormat;
import com.framora.web.dto.Dtos.DashboardResponse;
import com.framora.web.dto.Dtos.OverviewItem;
import com.framora.web.dto.Dtos.PendingTask;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * FR-24: dashboard of the editor. A revision round is every version after version 1 (versions that
 * failed to process do not count). What happens when the rounds run out is still open (SRS Appendix C,
 * issue 4): by default only a warning flag is set, and {@code framora.revisions.enforce-limit} can turn
 * it into a hard limit on uploads.
 */
@Service
@RequiredArgsConstructor
public class DashboardService {

    private static final int MAX_TASKS = 50;

    private final ProjectRepository projects;
    private final VideoVersionRepository versions;
    private final ChangeRequestRepository changeRequests;
    private final CommentRepository comments;
    private final MessageRepository messages;
    private final PaymentRepository payments;
    private final AccessGuard guard;

    @Transactional(readOnly = true)
    public DashboardResponse project(FramoraPrincipal caller, Long projectId) {
        Project project = guard.editorProject(caller, projectId);
        LocalDate today = LocalDate.now();

        List<VideoVersion> all = versions.findByProjectIdOrderByVersionNumberAsc(projectId);
        VideoVersion latest = all.isEmpty() ? null : all.get(all.size() - 1);

        long open = changeRequests.countByProjectIdAndStatus(projectId, ChangeStatus.OPEN);
        long inProgress = changeRequests.countByProjectIdAndStatus(projectId, ChangeStatus.IN_PROGRESS);
        long awaiting =
                changeRequests.countByProjectIdAndStatus(projectId, ChangeStatus.AWAITING_CLIENT_CLARIFICATION);

        long unansweredComments = 0;
        for (VideoVersion v : all) {
            if (v.getStatus() == VideoStatus.READY) {
                unansweredComments += comments.countUnanswered(v.getId(), ActorType.CLIENT, ActorType.EDITOR);
            }
        }
        long unansweredMessages = messages.countUnansweredClientMessages(
                projectId, ActorType.CLIENT, ActorType.EDITOR, Instant.EPOCH);

        int used = usedRounds(all);
        int included = project.getIncludedRevisions();

        List<PendingTask> tasks = changeRequests
                .findByProjectIdAndStatusNot(projectId, ChangeStatus.RESOLVED, PageRequest.of(0, MAX_TASKS, Sort.by("id")))
                .stream()
                .map(cr -> {
                    Comment c = cr.getComment();
                    Long ts = c.getTimestampMs();
                    return new PendingTask(
                            cr.getId(),
                            c.getId(),
                            c.getVersion().getId(),
                            ts,
                            ts == null ? null : TimeFormat.timestamp(ts),
                            c.getText(),
                            cr.getStatus());
                })
                .toList();

        ProjectStatus status = project.getStatus();
        boolean approved = status == ProjectStatus.APPROVED || status == ProjectStatus.PAID || status == ProjectStatus.DELIVERED;

        return new DashboardResponse(
                project.getId(),
                project.getTitle(),
                project.getClientName(),
                status,
                project.getDeadline(),
                daysUntil(project.getDeadline(), today),
                isOverdue(project, today),
                open + inProgress + awaiting,
                open,
                inProgress,
                awaiting,
                unansweredComments,
                unansweredMessages,
                included,
                used,
                Math.max(0, included - used),
                used > included,
                latest == null ? null : latest.getVersionNumber(),
                latest == null ? null : latest.getStatus(),
                approved,
                payments.existsByProjectIdAndStatus(projectId, PaymentStatus.PAID),
                tasks);
    }

    /** One line per project for the project list: pending work and the nearest deadlines first. */
    @Transactional(readOnly = true)
    public List<OverviewItem> overview(FramoraPrincipal caller) {
        guard.requireEditor(caller);
        LocalDate today = LocalDate.now();
        return projects.findByEditorIdAndDeletedAtIsNullOrderByCreatedAtDesc(caller.userId()).stream()
                .map(p -> {
                    List<VideoVersion> all = versions.findByProjectIdOrderByVersionNumberAsc(p.getId());
                    return new OverviewItem(
                            p.getId(),
                            p.getTitle(),
                            p.getClientName(),
                            p.getDeadline(),
                            daysUntil(p.getDeadline(), today),
                            p.getStatus(),
                            changeRequests.countByProjectIdAndStatusNot(p.getId(), ChangeStatus.RESOLVED),
                            Math.max(0, p.getIncludedRevisions() - usedRounds(all)));
                })
                .toList();
    }

    private int usedRounds(List<VideoVersion> all) {
        long ok = all.stream().filter(v -> v.getStatus() != VideoStatus.FAILED).count();
        return (int) Math.max(0, ok - 1);
    }

    private Long daysUntil(LocalDate deadline, LocalDate today) {
        return deadline == null ? null : ChronoUnit.DAYS.between(today, deadline);
    }

    private boolean isOverdue(Project project, LocalDate today) {
        boolean stillWorking = project.getStatus() == ProjectStatus.DRAFT || project.getStatus() == ProjectStatus.IN_REVIEW;
        return stillWorking && project.getDeadline() != null && project.getDeadline().isBefore(today);
    }
}
