package com.framora.web.dto;

import com.fasterxml.jackson.databind.JsonNode;
import com.framora.domain.ActorType;
import com.framora.domain.ChangeStatus;
import com.framora.domain.DrawingTool;
import com.framora.domain.MessageMode;
import com.framora.domain.NotificationType;
import com.framora.domain.ProjectStatus;
import com.framora.domain.Role;
import com.framora.domain.User;
import com.framora.domain.VideoStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.FutureOrPresent;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.springframework.data.domain.Page;

/** Request and response bodies of the REST API. Entities are never sent to the client directly. */
public final class Dtos {

    private Dtos() {}

    // ------------------------------------------------------------------ auth (FR-1, FR-2)

    public record RegisterRequest(
            @NotBlank @Size(max = 100) String name,
            @NotBlank @Email @Size(max = 190) String email,
            @NotBlank @Size(min = 8, max = 72, message = "Password must be 8 to 72 characters long.")
                    String password) {}

    public record LoginRequest(@NotBlank String email, @NotBlank String password) {}

    public record UserResponse(Long id, String name, String email, Role role, boolean enabled, Instant createdAt) {
        public static UserResponse of(User u) {
            return new UserResponse(
                    u.getId(), u.getName(), u.getEmail(), u.getRole(), u.isEnabled(), u.getCreatedAt());
        }
    }

    public record AuthResponse(String token, Instant expiresAt, UserResponse user) {}

    /** Who is calling: an editor (user filled) or a client with a review link (project filled). */
    public record SessionResponse(
            ActorType type, UserResponse user, Long projectId, String projectTitle, String displayName) {}

    // ------------------------------------------------------------------ projects (FR-3, FR-6, FR-7)

    public record CreateProjectRequest(
            @NotBlank @Size(max = 200) String title,
            @NotBlank @Size(max = 100) String clientName,
            @NotNull @FutureOrPresent LocalDate deadline,
            @Min(0) @Max(50) Integer includedRevisions,
            @DecimalMin("0.00") @Digits(integer = 10, fraction = 2) BigDecimal agreedAmount,
            @Pattern(regexp = "^[A-Za-z]{3}$", message = "Currency must be a 3 letter code such as INR.")
                    String currency,
            @Size(max = 500) String paymentInstructions) {}

    public record UpdateProjectRequest(
            @Size(max = 200) String title,
            @Size(max = 100) String clientName,
            LocalDate deadline,
            @Min(0) @Max(50) Integer includedRevisions,
            @DecimalMin("0.00") @Digits(integer = 10, fraction = 2) BigDecimal agreedAmount,
            @Size(max = 500) String paymentInstructions) {}

    public record ReviewLinkRequest(Instant expiresAt) {}

    public record ReviewLinkResponse(String token, String url, Instant expiresAt, boolean revoked, boolean active) {}

    public record ProjectResponse(
            Long id,
            String title,
            String clientName,
            LocalDate deadline,
            int includedRevisions,
            int usedRevisions,
            BigDecimal agreedAmount,
            String currency,
            String paymentInstructions,
            ProjectStatus status,
            Instant createdAt,
            int versionCount,
            VersionResponse latestVersion,
            ReviewLinkResponse reviewLink) {}

    // ------------------------------------------------------------------ versions (FR-4, FR-5, FR-16)

    public record VersionResponse(
            Long id,
            int versionNumber,
            String originalFilename,
            long sizeBytes,
            VideoStatus status,
            String failureReason,
            boolean locked,
            boolean approved,
            String previewPath,
            String thumbnailPath,
            Instant createdAt) {}

    /** Counts of change requests per status for one version (section 3.8). */
    public record RevisionSummary(
            Long versionId,
            int versionNumber,
            long open,
            long inProgress,
            long awaitingClientClarification,
            long resolved,
            long total) {}

    // ------------------------------------------------------------------ comments (FR-8, FR-9, FR-10)

    public record PointDto(
            @NotNull @DecimalMin("0.0") @DecimalMax("1.0") Double x,
            @NotNull @DecimalMin("0.0") @DecimalMax("1.0") Double y) {}

    /** Drawing on a paused frame. Points are relative to the frame (0 to 1), so they scale with the player. */
    public record DrawingDto(
            @NotNull DrawingTool tool,
            @Pattern(regexp = "^#[0-9a-fA-F]{6}$", message = "Colour must look like #FF0000.") String color,
            @DecimalMin("1.0") @DecimalMax("20.0") Double strokeWidth,
            @NotEmpty @Size(max = 5000) List<@Valid PointDto> points) {}

    public record CommentRequest(
            @NotBlank @Size(max = 4000) String text,
            @NotNull @PositiveOrZero Long timestampMs,
            @Valid DrawingDto drawing) {}

    public record ReplyRequest(@NotBlank @Size(max = 4000) String text) {}

    public record ChangeRequestInfo(Long id, ChangeStatus status, Long reopenedFromId, Instant resolvedAt) {}

    public record CommentResponse(
            Long id,
            Long versionId,
            Long parentId,
            ActorType authorType,
            String authorName,
            String text,
            Long timestampMs,
            String timestampLabel,
            JsonNode drawing,
            AttachmentInfo audio,
            ChangeRequestInfo changeRequest,
            List<CommentResponse> replies,
            Instant createdAt) {}

    // ------------------------------------------------------------------ change requests (FR-14, FR-15, FR-18)

    public record StatusUpdateRequest(@NotNull ChangeStatus status) {}

    public record ReopenRequest(@NotBlank @Size(max = 1000) String reason) {}

    public record RevisionRequestBody(@Size(max = 2000) String note) {}

    public record RevisionRequestResponse(long openRequests) {}

    public record ChangeRequestResponse(
            Long id,
            Long commentId,
            Long versionId,
            Long timestampMs,
            String timestampLabel,
            String text,
            ChangeStatus status,
            Long reopenedFromId,
            Instant createdAt,
            Instant resolvedAt) {}

    // ------------------------------------------------------------------ chat (FR-11, FR-13, FR-26)

    public record PostMessageRequest(@NotBlank @Size(max = 4000) String text, Long commentId) {}

    public record PinRequest(@NotNull Boolean pinned) {}

    public record AttachmentInfo(String name, long size, String contentType) {}

    public record MessageResponse(
            Long id,
            MessageMode mode,
            Long commentId,
            ActorType senderType,
            String senderName,
            String text,
            boolean pinned,
            AttachmentInfo attachment,
            Instant createdAt) {}

    public record PageResponse<T>(List<T> content, int page, int size, long totalElements, int totalPages) {
        public static <T> PageResponse<T> of(Page<?> page, List<T> content) {
            return new PageResponse<>(
                    content, page.getNumber(), page.getSize(), page.getTotalElements(), page.getTotalPages());
        }
    }

    // ------------------------------------------------------------------ approval, payment, delivery (FR-19..FR-23)

    public record ApproveRequest(@NotNull Boolean confirm) {}

    public record ApprovalResponse(
            Long id,
            Long versionId,
            int versionNumber,
            String approverName,
            Instant approvedAt,
            long openChangeRequests) {}

    public record FinalStatusResponse(
            boolean approved,
            Long approvedVersionId,
            Integer approvedVersionNumber,
            boolean paymentRequired,
            boolean paid,
            boolean directSubmitted,
            String directReference,
            boolean canDownload,
            ProjectStatus projectStatus,
            List<String> availableFormats) {}

    public record OrderResponse(String provider, String orderId, long amountMinor, String currency, String publicKey) {}

    public record VerifyPaymentRequest(
            @NotBlank String orderId, @NotBlank String paymentId, @NotBlank String signature) {}

    public record DirectPaymentRequest(@NotBlank @Size(max = 100) String reference) {}

    public record PaymentResponse(String orderId, String status, boolean paid) {}

    // ------------------------------------------------------------------ dashboard (FR-24)

    public record PendingTask(
            Long changeRequestId,
            Long commentId,
            Long versionId,
            Long timestampMs,
            String timestampLabel,
            String text,
            ChangeStatus status) {}

    public record DashboardResponse(
            Long projectId,
            String title,
            String clientName,
            ProjectStatus status,
            LocalDate nextDeadline,
            Long daysUntilDeadline,
            boolean overdue,
            long pendingChanges,
            long openCount,
            long inProgressCount,
            long awaitingClarificationCount,
            long unansweredClientComments,
            long unansweredClientMessages,
            int includedRevisions,
            int usedRevisionRounds,
            int remainingRevisionRounds,
            boolean overRevisionLimit,
            Integer latestVersionNumber,
            VideoStatus latestVersionStatus,
            boolean approved,
            boolean paid,
            List<PendingTask> pendingTasks) {}

    public record OverviewItem(
            Long projectId,
            String title,
            String clientName,
            LocalDate deadline,
            Long daysUntilDeadline,
            ProjectStatus status,
            long pendingChanges,
            int remainingRevisionRounds) {}

    // ------------------------------------------------------------------ private notes and notifications (FR-25, FR-27)

    public record NoteRequest(@NotBlank @Size(max = 4000) String text) {}

    public record NoteResponse(Long id, String text, Instant createdAt, Instant updatedAt) {}

    public record NotificationResponse(
            Long id, Long projectId, NotificationType type, String text, Long refId, boolean seen, Instant createdAt) {}

    // ------------------------------------------------------------------ media access

    /** Token for {@code ?mediaToken=} on video, thumbnail and attachment URLs (editors only). */
    public record MediaTokenResponse(String token, Instant expiresAt) {}

    /** Development only: pays an order of the mock payment gateway. */
    public record MockPayRequest(@NotBlank String orderId) {}

    // ------------------------------------------------------------------ admin and realtime

    public record SetEnabledRequest(@NotNull Boolean enabled) {}

    public record AdminStatsResponse(
            long users, long editors, long projects, long versions, long storedBytes, long approvals) {}

    /** Message pushed to /topic/projects/{id} over WebSocket (FR-12). */
    public record RealtimeEvent(String type, Object payload, Instant at) {}
}
