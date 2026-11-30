package com.framora.service;

import com.framora.config.AppProperties;
import com.framora.domain.Project;
import com.framora.domain.ProjectStatus;
import com.framora.repository.ProjectRepository;
import com.framora.security.AccessGuard;
import com.framora.security.FramoraPrincipal;
import com.framora.web.dto.Dtos.ReviewLinkResponse;
import com.framora.web.error.ApiException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** FR-6 and FR-7: secure, hard-to-guess, expiring and revocable review links. */
@Service
@RequiredArgsConstructor
public class ReviewLinkService {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final ProjectRepository projects;
    private final AccessGuard guard;
    private final AppProperties props;

    /** Checks a token coming from a client. Never throws, so the caller can explain the reason. */
    @Transactional(readOnly = true)
    public Resolution resolve(String token) {
        if (token == null || token.length() < 20 || token.length() > 64) {
            return Resolution.of(Resolution.Status.INVALID);
        }
        Optional<Project> found = projects.findByReviewTokenAndDeletedAtIsNull(token);
        if (found.isEmpty()) {
            return Resolution.of(Resolution.Status.INVALID);
        }
        Project project = found.get();
        if (project.isReviewRevoked()) {
            return Resolution.of(Resolution.Status.REVOKED);
        }
        if (project.getReviewExpiresAt() != null && project.getReviewExpiresAt().isBefore(Instant.now())) {
            return Resolution.of(Resolution.Status.EXPIRED);
        }
        return new Resolution(Resolution.Status.VALID, project.getId(), project.getClientName());
    }

    /** Creates a new link. An older link of the same project stops working immediately. */
    @Transactional
    public ReviewLinkResponse generate(FramoraPrincipal caller, Long projectId, Instant expiresAt) {
        Project project = guard.editorProject(caller, projectId);
        checkExpiry(expiresAt);
        project.setReviewToken(newToken());
        project.setReviewRevoked(false);
        project.setReviewExpiresAt(expiresAt);
        if (project.getStatus() == ProjectStatus.DRAFT) {
            project.setStatus(ProjectStatus.IN_REVIEW);
        }
        return describe(project);
    }

    @Transactional(readOnly = true)
    public ReviewLinkResponse get(FramoraPrincipal caller, Long projectId) {
        return describe(guard.editorProject(caller, projectId));
    }

    @Transactional
    public ReviewLinkResponse updateExpiry(FramoraPrincipal caller, Long projectId, Instant expiresAt) {
        Project project = guard.editorProject(caller, projectId);
        if (project.getReviewToken() == null) {
            throw ApiException.conflict("This project has no review link yet. Create one first.");
        }
        checkExpiry(expiresAt);
        project.setReviewExpiresAt(expiresAt);
        return describe(project);
    }

    @Transactional
    public ReviewLinkResponse revoke(FramoraPrincipal caller, Long projectId) {
        Project project = guard.editorProject(caller, projectId);
        if (project.getReviewToken() == null) {
            throw ApiException.conflict("This project has no review link yet.");
        }
        project.setReviewRevoked(true);
        return describe(project);
    }

    /** Link details for the editor, or null when the project was never shared. */
    public ReviewLinkResponse describe(Project project) {
        if (project.getReviewToken() == null) {
            return null;
        }
        boolean expired =
                project.getReviewExpiresAt() != null && project.getReviewExpiresAt().isBefore(Instant.now());
        boolean active = !project.isReviewRevoked() && !expired;
        String base = props.frontendUrl().replaceAll("/+$", "");
        return new ReviewLinkResponse(
                project.getReviewToken(),
                base + "/review/" + project.getReviewToken(),
                project.getReviewExpiresAt(),
                project.isReviewRevoked(),
                active);
    }

    private void checkExpiry(Instant expiresAt) {
        if (expiresAt != null && !expiresAt.isAfter(Instant.now())) {
            throw ApiException.badRequest("The expiry date must be in the future.");
        }
    }

    /** 256 random bits, URL safe, 43 characters. */
    private String newToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public record Resolution(Status status, Long projectId, String clientName) {

        public enum Status {
            VALID,
            INVALID,
            REVOKED,
            EXPIRED
        }

        static Resolution of(Status status) {
            return new Resolution(status, null, null);
        }
    }
}
