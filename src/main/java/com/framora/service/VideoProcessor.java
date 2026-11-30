package com.framora.service;

import com.framora.config.AppProperties;
import com.framora.domain.NotificationType;
import com.framora.domain.Project;
import com.framora.domain.VideoStatus;
import com.framora.domain.VideoVersion;
import com.framora.repository.VideoVersionRepository;
import com.framora.storage.StorageService;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * FR-5: creates the lower-resolution preview copy and a thumbnail with FFmpeg, in the background after
 * an upload. The original file is never touched. With {@code framora.ffmpeg.enabled=false} (development)
 * the preview is simply a copy of the original.
 */
@Slf4j
@Component
public class VideoProcessor {

    private final VideoVersionRepository versions;
    private final StorageService storage;
    private final AppProperties props;
    private final PlatformTransactionManager txManager;
    private final NotificationService notifications;
    private final RealtimeService realtime;
    private final VideoMapper mapper;

    public VideoProcessor(
            VideoVersionRepository versions,
            StorageService storage,
            AppProperties props,
            PlatformTransactionManager txManager,
            NotificationService notifications,
            RealtimeService realtime,
            VideoMapper mapper) {
        this.versions = versions;
        this.storage = storage;
        this.props = props;
        this.txManager = txManager;
        this.notifications = notifications;
        this.realtime = realtime;
        this.mapper = mapper;
    }

    /** Runs on a background thread. Always removes {@code source} when it is done. */
    @Async
    public void process(Long versionId, Path source) {
        Path workDir = null;
        try {
            Info info = tx().execute(s -> versions.findById(versionId)
                    .map(v -> new Info(v.getProject().getId(), v.getVersionNumber(), v.getContentType()))
                    .orElse(null));
            if (info == null) {
                return; // version was removed in the meantime
            }
            String base = "projects/%d/versions/%d/".formatted(info.projectId(), info.versionNumber());
            final String previewKey = base + "preview.mp4";
            workDir = Files.createTempDirectory("framora-proc-");

            Path previewFile;
            String previewType;
            String thumbnailKey = null;
            if (props.ffmpeg().enabled()) {
                previewFile = workDir.resolve("preview.mp4");
                run(previewCommand(source, previewFile), workDir.resolve("preview.log"));
                previewType = "video/mp4";
            } else {
                previewFile = source;
                previewType = info.contentType();
            }
            storage.delete(previewKey);
            storage.putFile(previewKey, previewFile, previewType);

            if (props.ffmpeg().enabled()) {
                Path thumb = workDir.resolve("thumbnail.jpg");
                if (makeThumbnail(source, thumb, workDir)) {
                    thumbnailKey = base + "thumbnail.jpg";
                    storage.delete(thumbnailKey);
                    storage.putFile(thumbnailKey, thumb, "image/jpeg");
                }
            }

            final String finalThumbnailKey = thumbnailKey;
            final String finalPreviewType = previewType;
            tx().executeWithoutResult(s -> {
                VideoVersion v = versions.findById(versionId).orElseThrow();
                if (v.getStatus() != VideoStatus.PROCESSING) {
                    return;
                }
                v.setPreviewKey(previewKey);
                v.setPreviewContentType(finalPreviewType);
                v.setThumbnailKey(finalThumbnailKey);
                v.setStatus(VideoStatus.READY);
                v.setFailureReason(null);
                Project p = v.getProject();
                notifications.notifyClient(
                        p,
                        NotificationType.VERSION_READY,
                        "Version %d is ready for review.".formatted(v.getVersionNumber()),
                        v.getId());
                realtime.publish(p.getId(), "version.updated", mapper.toResponse(v));
            });
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            markFailed(versionId, "Processing was interrupted.");
        } catch (Exception e) {
            log.error("Could not process video version {}", versionId, e);
            markFailed(versionId, "The preview could not be created. Please upload the video again.");
        } finally {
            deleteQuietly(source);
            deleteTree(workDir);
        }
    }

    private void markFailed(Long versionId, String reason) {
        try {
            tx().executeWithoutResult(s -> versions.findById(versionId).filter(v -> v.getStatus() == VideoStatus.PROCESSING).ifPresent(v -> {
                v.setStatus(VideoStatus.FAILED);
                v.setFailureReason(reason);
                Project p = v.getProject();
                notifications.notifyEditor(
                        p,
                        NotificationType.VERSION_FAILED,
                        "Version %d could not be processed.".formatted(v.getVersionNumber()),
                        v.getId());
                realtime.publishToEditor(p.getId(), "version.updated", mapper.toResponse(v));
            }));
        } catch (RuntimeException e) {
            log.error("Could not mark version {} as failed", versionId, e);
        }
    }

    private List<String> previewCommand(Path source, Path target) {
        int height = props.ffmpeg().previewHeight();
        return List.of(
                props.ffmpeg().path(),
                "-y",
                "-nostdin",
                "-i", source.toString(),
                "-map", "0:v:0",
                "-map", "0:a:0?",
                // never upscale: keep the original height when it is already smaller
                "-vf", "scale=-2:'min(" + height + ",ih)'",
                "-c:v", "libx264",
                "-preset", "veryfast",
                "-crf", "26",
                "-pix_fmt", "yuv420p",
                "-c:a", "aac",
                "-b:a", "128k",
                // moov atom first, so playback starts before the whole file is downloaded
                "-movflags", "+faststart",
                target.toString());
    }

    /** One frame at one second, or at the very start for clips shorter than that. Failure is not fatal. */
    private boolean makeThumbnail(Path source, Path target, Path workDir) {
        for (String seek : List.of("1", "0")) {
            try {
                run(
                        List.of(
                                props.ffmpeg().path(), "-y", "-nostdin",
                                "-ss", seek,
                                "-i", source.toString(),
                                "-frames:v", "1",
                                "-vf", "scale=480:-2",
                                "-q:v", "4",
                                target.toString()),
                        workDir.resolve("thumbnail-" + seek + ".log"));
                if (Files.isRegularFile(target) && Files.size(target) > 0) {
                    return true;
                }
            } catch (IOException e) {
                log.debug("Thumbnail attempt at {}s failed: {}", seek, e.getMessage());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return false;
    }

    private void run(List<String> command, Path logFile) throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(true);
        builder.redirectOutput(logFile.toFile());
        Process process = builder.start();
        boolean finished = process.waitFor(props.ffmpeg().timeoutMinutes(), TimeUnit.MINUTES);
        if (!finished) {
            process.destroyForcibly();
            throw new IOException("ffmpeg timed out");
        }
        if (process.exitValue() != 0) {
            throw new IOException("ffmpeg exited with code " + process.exitValue() + ": " + tail(logFile));
        }
    }

    private String tail(Path file) {
        try {
            String text = Files.readString(file, StandardCharsets.UTF_8);
            return text.length() > 800 ? text.substring(text.length() - 800) : text;
        } catch (IOException | RuntimeException e) {
            return "(no log)";
        }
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

    private void deleteTree(Path dir) {
        if (dir == null) {
            return;
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(this::deleteQuietly);
        } catch (IOException e) {
            log.warn("Could not clean up {}", dir);
        }
    }

    private TransactionTemplate tx() {
        return new TransactionTemplate(txManager);
    }

    private record Info(Long projectId, int versionNumber, String contentType) {}
}
