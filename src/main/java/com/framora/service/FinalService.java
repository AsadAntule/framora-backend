package com.framora.service;

import com.framora.config.AppProperties;
import com.framora.domain.Approval;
import com.framora.domain.Delivery;
import com.framora.domain.NotificationType;
import com.framora.domain.Payment;
import com.framora.domain.PaymentStatus;
import com.framora.domain.Project;
import com.framora.domain.ProjectStatus;
import com.framora.domain.VideoVersion;
import com.framora.repository.ApprovalRepository;
import com.framora.repository.DeliveryRepository;
import com.framora.repository.PaymentRepository;
import com.framora.security.AccessGuard;
import com.framora.security.FramoraPrincipal;
import com.framora.storage.StorageService;
import com.framora.util.FileNames;
import com.framora.web.dto.Dtos.FinalStatusResponse;
import com.framora.web.error.ApiException;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * FR-23: the original final video (or client-chosen export format) is released only after the server
 * has checked the approval and (when a price was agreed) the verified payment.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FinalService {

    private static final Map<String, String> EXPORT_TYPES = Map.of(
            "mp4", "video/mp4",
            "mov", "video/quicktime",
            "webm", "video/webm",
            "mkv", "video/x-matroska");

    private final ApprovalRepository approvals;
    private final PaymentRepository payments;
    private final DeliveryRepository deliveries;
    private final AccessGuard guard;
    private final StorageService storage;
    private final AppProperties props;
    private final NotificationService notifications;
    private final RealtimeService realtime;

    @Transactional(readOnly = true)
    public FinalStatusResponse status(FramoraPrincipal caller, Long projectId) {
        return buildStatus(guard.project(caller, projectId));
    }

    /**
     * Checks everything on the server and returns the original file or requested format export.
     * Every release is recorded as a delivery.
     */
    @Transactional
    public FileTarget download(FramoraPrincipal caller, Long projectId, String format) {
        Project project = guard.clientProject(caller, projectId);
        FinalStatusResponse status = buildStatus(project);
        if (!status.approved()) {
            throw ApiException.forbidden("The final video is available after you approve the final version.");
        }
        if (status.paymentRequired() && !status.paid()) {
            throw new ApiException(HttpStatus.PAYMENT_REQUIRED, "Please complete the payment to download the final video.");
        }
        Approval approval = approvals
                .findFirstByProjectIdOrderByApprovedAtDescIdDesc(projectId)
                .orElseThrow(() -> ApiException.forbidden("The final video is available after you approve the final version."));
        VideoVersion version = approval.getVersion();
        if (version.isPurged() || version.getOriginalKey() == null) {
            throw ApiException.notFound("The final video is no longer available.");
        }

        String normalizedFormat = (format == null || format.isBlank())
                ? "original"
                : format.trim().toLowerCase(Locale.ROOT);
        if (!"original".equals(normalizedFormat) && !EXPORT_TYPES.containsKey(normalizedFormat)) {
            throw ApiException.badRequest("Unsupported download format. Choose original, mp4, mov, webm, or mkv.");
        }

        String originalExt = FileNames.extension(version.getOriginalFilename());
        String baseFilename = FileNames.safe(project.getTitle()) + "_v" + version.getVersionNumber();

        FileTarget target;
        if ("original".equals(normalizedFormat) || normalizedFormat.equalsIgnoreCase(originalExt)) {
            String filename = baseFilename + (originalExt.isEmpty() ? "" : "." + originalExt);
            target = new FileTarget(version.getOriginalKey(), filename, version.getContentType());
        } else {
            target = exportOrGetCached(projectId, version, normalizedFormat, baseFilename);
        }

        Delivery delivery = new Delivery();
        delivery.setProject(project);
        delivery.setVersion(version);
        delivery.setVersionNumber(version.getVersionNumber());
        delivery.setRecipientName(project.getClientName());
        deliveries.save(delivery);

        boolean first = project.getStatus() != ProjectStatus.DELIVERED;
        project.setStatus(ProjectStatus.DELIVERED);
        if (first) {
            notifications.notifyEditor(
                    project,
                    NotificationType.FINAL_DOWNLOADED,
                    project.getClientName() + " downloaded the final video (" + normalizedFormat + ").",
                    delivery.getId());
            realtime.publish(projectId, "project.delivered", Map.of("deliveredAt", delivery.getDeliveredAt()));
        }

        return target;
    }

    private FileTarget exportOrGetCached(Long projectId, VideoVersion version, String fmt, String baseFilename) {
        String exportKey = "projects/%d/versions/%d/exports/final.%s".formatted(projectId, version.getVersionNumber(), fmt);
        String contentType = EXPORT_TYPES.get(fmt);
        String downloadName = baseFilename + "." + fmt;

        if (storage.asResource(exportKey).isPresent()) {
            return new FileTarget(exportKey, downloadName, contentType);
        }

        Resource sourceRes = storage.asResource(version.getOriginalKey())
                .orElseThrow(() -> ApiException.badRequest(
                        "Only the original video format is available for this download."));

        Path tempIn = null;
        Path tempOut = null;
        Path logFile = null;
        try {
            String origExt = FileNames.extension(version.getOriginalFilename());
            tempIn = Files.createTempFile("framora-src-", origExt.isEmpty() ? ".bin" : "." + origExt);
            try (InputStream in = sourceRes.getInputStream()) {
                Files.copy(in, tempIn, StandardCopyOption.REPLACE_EXISTING);
            }
            tempOut = Files.createTempFile("framora-export-", "." + fmt);
            Files.deleteIfExists(tempOut);
            logFile = Files.createTempFile("framora-export-log-", ".txt");

            ProcessBuilder builder = new ProcessBuilder(exportCommand(tempIn, tempOut, fmt));
            builder.redirectErrorStream(true);
            builder.redirectOutput(logFile.toFile());
            Process process = builder.start();
            boolean done = process.waitFor(props.ffmpeg().timeoutMinutes(), TimeUnit.MINUTES);
            if (!done) {
                process.destroyForcibly();
                throw ApiException.internal("Format conversion timed out. Try downloading the original file.");
            }
            if (process.exitValue() != 0 || !Files.isRegularFile(tempOut)) {
                log.error("FFmpeg export failed ({}): {}", fmt, readTail(logFile));
                throw ApiException.internal("Could not convert video to " + fmt.toUpperCase(Locale.ROOT) + ". Try downloading Original.");
            }

            try {
                storage.putFile(exportKey, tempOut, contentType);
            } catch (FileAlreadyExistsException ignored) {
                // Another request finished caching the same export first.
            }
            return new FileTarget(exportKey, downloadName, contentType);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw ApiException.internal("Export was interrupted.");
        } catch (IOException e) {
            log.error("Export failed for project {} format {}", projectId, fmt, e);
            throw ApiException.badRequest("Could not convert to that format right now. Please download the Original file instead.");
        } finally {
            deleteQuietly(tempIn);
            deleteQuietly(tempOut);
            deleteQuietly(logFile);
        }
    }

    private List<String> exportCommand(Path src, Path dst, String fmt) {
        String ffmpeg = props.ffmpeg().path();
        return switch (fmt) {
            case "mp4" -> List.of(
                    ffmpeg, "-y", "-nostdin", "-i", src.toString(),
                    "-c:v", "libx264", "-preset", "veryfast", "-crf", "20", "-pix_fmt", "yuv420p",
                    "-c:a", "aac", "-b:a", "192k", "-movflags", "+faststart", dst.toString());
            case "mov" -> List.of(
                    ffmpeg, "-y", "-nostdin", "-i", src.toString(),
                    "-c:v", "libx264", "-preset", "veryfast", "-crf", "20", "-pix_fmt", "yuv420p",
                    "-c:a", "aac", "-b:a", "192k", "-f", "mov", dst.toString());
            case "webm" -> List.of(
                    ffmpeg, "-y", "-nostdin", "-i", src.toString(),
                    "-c:v", "libvpx-vp9", "-crf", "30", "-b:v", "0",
                    "-c:a", "libopus", "-b:a", "128k", dst.toString());
            default -> List.of(
                    ffmpeg, "-y", "-nostdin", "-i", src.toString(),
                    "-c:v", "libx264", "-preset", "veryfast", "-crf", "20",
                    "-c:a", "aac", "-b:a", "192k", dst.toString());
        };
    }

    private String readTail(Path file) {
        try {
            String text = Files.readString(file, StandardCharsets.UTF_8);
            return text.length() > 600 ? text.substring(text.length() - 600) : text;
        } catch (IOException e) {
            return "";
        }
    }

    private void deleteQuietly(Path p) {
        if (p == null) return;
        try { Files.deleteIfExists(p); } catch (IOException ignored) {}
    }

    FinalStatusResponse buildStatus(Project project) {
        Approval latest = approvals
                .findFirstByProjectIdOrderByApprovedAtDescIdDesc(project.getId())
                .orElse(null);
        boolean paymentRequired = isPaymentRequired(project);
        boolean paid = payments.existsByProjectIdAndStatus(project.getId(), PaymentStatus.PAID);
        Optional<Payment> pendingDirect = payments.findFirstByProjectIdAndStatusOrderByIdDesc(
                project.getId(), PaymentStatus.PENDING_CONFIRMATION);

        ProjectStatus status = project.getStatus();
        boolean approved = latest != null
                && (status == ProjectStatus.APPROVED || status == ProjectStatus.PAID || status == ProjectStatus.DELIVERED);
        boolean canDownload = approved && (!paymentRequired || paid);
        List<String> formats = "local".equalsIgnoreCase(props.storage().type())
                ? List.of("original", "mp4", "mov", "webm", "mkv")
                : List.of("original");
        return new FinalStatusResponse(
                approved,
                latest == null ? null : latest.getVersion().getId(),
                latest == null ? null : latest.getVersionNumber(),
                paymentRequired,
                paid,
                !paid && pendingDirect.isPresent(),
                pendingDirect.map(Payment::getGatewayPaymentId).orElse(null),
                canDownload,
                status,
                formats);
    }

    /** A project without an agreed price is released right after approval. */
    static boolean isPaymentRequired(Project project) {
        return project.getAgreedAmount() != null && project.getAgreedAmount().compareTo(BigDecimal.ZERO) > 0;
    }
}
