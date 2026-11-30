package com.framora.service;

import com.framora.config.AppProperties;
import com.framora.domain.Project;
import com.framora.domain.VideoVersion;
import com.framora.repository.ChangeRequestRepository;
import com.framora.repository.CommentRepository;
import com.framora.repository.MessageRepository;
import com.framora.repository.NotificationRepository;
import com.framora.repository.PrivateNoteRepository;
import com.framora.repository.ProjectRepository;
import com.framora.repository.UserRepository;
import com.framora.repository.VideoVersionRepository;
import com.framora.security.AccessGuard;
import com.framora.security.FramoraPrincipal;
import com.framora.security.JwtService;
import com.framora.storage.StorageService;
import com.framora.util.TextSanitizer;
import com.framora.web.dto.Dtos.CreateProjectRequest;
import com.framora.web.dto.Dtos.MediaTokenResponse;
import com.framora.web.dto.Dtos.ProjectResponse;
import com.framora.web.dto.Dtos.UpdateProjectRequest;
import com.framora.web.error.ApiException;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** FR-3: project creation, listing, editing and (confirmed) deletion. */
@Service
@RequiredArgsConstructor
public class ProjectService {

    private static final int DEFAULT_REVISION_ROUNDS = 2;

    private final ProjectRepository projects;
    private final UserRepository users;
    private final VideoVersionRepository versions;
    private final CommentRepository comments;
    private final ChangeRequestRepository changeRequests;
    private final MessageRepository messages;
    private final PrivateNoteRepository notes;
    private final NotificationRepository notifications;
    private final AccessGuard guard;
    private final ReviewLinkService reviewLinks;
    private final VideoMapper videoMapper;
    private final StorageService storage;
    private final AppProperties props;
    private final JwtService jwt;
    private final com.framora.repository.PaymentRepository payments;

    @Transactional
    public ProjectResponse create(FramoraPrincipal caller, CreateProjectRequest request) {
        guard.requireEditor(caller);
        String title = TextSanitizer.cleanOrEmpty(request.title());
        String clientName = TextSanitizer.cleanOrEmpty(request.clientName());
        if (title.isBlank() || clientName.isBlank()) {
            throw ApiException.badRequest("Please enter a project title and the client's name.");
        }
        Project project = new Project();
        project.setEditor(users.getReferenceById(caller.userId()));
        project.setTitle(title);
        project.setClientName(clientName);
        project.setDeadline(request.deadline());
        project.setIncludedRevisions(
                request.includedRevisions() != null ? request.includedRevisions() : DEFAULT_REVISION_ROUNDS);
        project.setAgreedAmount(request.agreedAmount());
        project.setCurrency(
                request.currency() != null
                        ? request.currency().toUpperCase(Locale.ROOT)
                        : props.payment().defaultCurrency());
        String instructions = TextSanitizer.cleanOrEmpty(request.paymentInstructions());
        project.setPaymentInstructions(instructions.isBlank() ? null : instructions);
        projects.save(project);
        return toResponse(project, true);
    }

    @Transactional(readOnly = true)
    public List<ProjectResponse> list(FramoraPrincipal caller) {
        guard.requireEditor(caller);
        return projects.findByEditorIdAndDeletedAtIsNullOrderByCreatedAtDesc(caller.userId()).stream()
                .map(p -> toResponse(p, true))
                .toList();
    }

    /** Editors see the review link, clients get the same project without it. */
    @Transactional(readOnly = true)
    public ProjectResponse get(FramoraPrincipal caller, Long projectId) {
        Project project = guard.project(caller, projectId);
        return toResponse(project, caller.isEditor());
    }

    @Transactional
    public ProjectResponse update(FramoraPrincipal caller, Long projectId, UpdateProjectRequest request) {
        Project project = guard.editorProject(caller, projectId);
        if (request.title() != null) {
            String title = TextSanitizer.cleanOrEmpty(request.title());
            if (title.isBlank()) {
                throw ApiException.badRequest("The project title cannot be empty.");
            }
            project.setTitle(title);
        }
        if (request.clientName() != null) {
            String clientName = TextSanitizer.cleanOrEmpty(request.clientName());
            if (clientName.isBlank()) {
                throw ApiException.badRequest("The client's name cannot be empty.");
            }
            project.setClientName(clientName);
        }
        if (request.deadline() != null) {
            project.setDeadline(request.deadline());
        }
        if (request.includedRevisions() != null) {
            project.setIncludedRevisions(request.includedRevisions());
        }
        if (request.agreedAmount() != null) {
            boolean locked = project.getStatus() == com.framora.domain.ProjectStatus.APPROVED
                    || project.getStatus() == com.framora.domain.ProjectStatus.PAID
                    || project.getStatus() == com.framora.domain.ProjectStatus.DELIVERED
                    || payments.existsByProjectId(projectId);
            if (locked && project.getAgreedAmount() != null
                    && request.agreedAmount().compareTo(project.getAgreedAmount()) != 0) {
                throw ApiException.conflict("The price cannot be changed after approval or once a payment was started.");
            }
            if (!locked) {
                project.setAgreedAmount(request.agreedAmount());
            }
        }
        if (request.paymentInstructions() != null) {
            String instructions = TextSanitizer.cleanOrEmpty(request.paymentInstructions());
            project.setPaymentInstructions(instructions.isBlank() ? null : instructions);
        }
        return toResponse(project, true);
    }

    /**
     * SRS 5.2 and 6: needs confirmation and removes files, comments, chats and notes. The project row,
     * version metadata, approvals and payments stay as permanent history, and the review link stops working.
     */
    @Transactional
    public void delete(FramoraPrincipal caller, Long projectId, boolean confirmed) {
        if (!confirmed) {
            throw ApiException.badRequest(
                    "Please confirm the deletion. It removes all comments, chats and versions of this project.");
        }
        Project project = guard.editorProject(caller, projectId);
        if (project.getStatus() == com.framora.domain.ProjectStatus.PAID) {
            throw ApiException.conflict("The client has paid but has not downloaded the final video yet. Please delete the project after delivery.");
        }

        notifications.deleteAllByProject(projectId);
        notes.deleteAllByProject(projectId);
        messages.deleteAllByProject(projectId);
        changeRequests.deleteReopenedByProject(projectId);
        changeRequests.deleteAllByProject(projectId);
        comments.deleteRepliesByProject(projectId);
        comments.deleteAllByProject(projectId);

        for (VideoVersion version : versions.findByProjectIdOrderByVersionNumberAsc(projectId)) {
            version.setOriginalKey(null);
            version.setPreviewKey(null);
            version.setThumbnailKey(null);
            version.setPurged(true);
        }
        project.setReviewRevoked(true);
        project.setReviewToken(null);
        project.setDeletedAt(Instant.now());

        // Files are removed only after the database change is committed.
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                storage.deletePrefix("projects/" + projectId + "/");
            }
        });
    }

    /** Long-lived token for video and attachment URLs of one project, for the editor's browser. */
    @Transactional(readOnly = true)
    public MediaTokenResponse mediaToken(FramoraPrincipal caller, Long projectId) {
        guard.editorProject(caller, projectId);
        com.framora.domain.User user = users.findById(caller.userId())
                .orElseThrow(() -> ApiException.unauthorized("Your session has expired. Please log in again."));
        JwtService.IssuedToken token = jwt.issueMedia(user, projectId);
        return new MediaTokenResponse(token.token(), token.expiresAt());
    }

    private ProjectResponse toResponse(Project project, boolean includeReviewLink) {
        // Clients only ever see versions that are ready, never processing or failed ones.
        List<VideoVersion> all = versions.findByProjectIdOrderByVersionNumberAsc(project.getId());
        List<VideoVersion> visible = all.stream()
                .filter(v -> includeReviewLink || v.getStatus() == com.framora.domain.VideoStatus.READY)
                .toList();
        int usedRevisions = (int) Math.max(0, all.stream()
                .filter(v -> v.getStatus() != com.framora.domain.VideoStatus.FAILED)
                .count() - 1);
        VideoVersion latest = visible.isEmpty() ? null : visible.get(visible.size() - 1);
        return new ProjectResponse(
                project.getId(),
                project.getTitle(),
                project.getClientName(),
                project.getDeadline(),
                project.getIncludedRevisions(),
                usedRevisions,
                project.getAgreedAmount(),
                project.getCurrency(),
                project.getPaymentInstructions(),
                project.getStatus(),
                project.getCreatedAt(),
                visible.size(),
                latest == null ? null : videoMapper.toResponse(latest),
                includeReviewLink ? reviewLinks.describe(project) : null);
    }
}
