package com.framora.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.framora.config.AppProperties;
import com.framora.domain.ChangeRequest;
import com.framora.domain.Comment;
import com.framora.domain.DrawingTool;
import com.framora.domain.NotificationType;
import com.framora.domain.Project;
import com.framora.domain.VideoStatus;
import com.framora.domain.VideoVersion;
import com.framora.repository.ChangeRequestRepository;
import com.framora.repository.CommentRepository;
import com.framora.security.AccessGuard;
import com.framora.security.FramoraPrincipal;
import com.framora.storage.StorageService;
import com.framora.util.FileNames;
import com.framora.util.TextSanitizer;
import com.framora.util.TimeFormat;
import com.framora.web.dto.Dtos.AttachmentInfo;
import com.framora.web.dto.Dtos.ChangeRequestInfo;
import com.framora.web.dto.Dtos.CommentRequest;
import com.framora.web.dto.Dtos.CommentResponse;
import com.framora.web.dto.Dtos.DrawingDto;
import com.framora.web.dto.Dtos.ReplyRequest;
import com.framora.web.error.ApiException;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/**
 * FR-8, FR-9, FR-10, FR-17: timestamp comments with optional drawings or voice recordings, and reply threads.
 * Every comment belongs to exactly one video version and is never moved to another one.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CommentService {

    private static final String DEFAULT_COLOR = "#FF3B30";
    private static final double DEFAULT_STROKE = 3.0;

    private static final Map<String, String> AUDIO_TYPES = Map.of(
            "webm", "audio/webm",
            "ogg", "audio/ogg",
            "m4a", "audio/mp4",
            "mp4", "audio/mp4",
            "mp3", "audio/mpeg",
            "wav", "audio/wav",
            "aac", "audio/aac");

    private final CommentRepository comments;
    private final ChangeRequestRepository changeRequests;
    private final AccessGuard guard;
    private final VideoService videoService;
    private final NotificationService notifications;
    private final RealtimeService realtime;
    private final StorageService storage;
    private final AppProperties props;
    private final ObjectMapper objectMapper;
    private final Validator validator;

    /** Top-level comments of one version, ordered by timestamp, each with its replies. */
    @Transactional(readOnly = true)
    public List<CommentResponse> list(FramoraPrincipal caller, Long projectId, Long versionId) {
        videoService.requireVersion(caller, projectId, versionId);
        List<Comment> tops = comments.findByVersionIdAndParentIsNullOrderByTimestampMsAscIdAsc(versionId);
        if (tops.isEmpty()) {
            return List.of();
        }
        List<Long> ids = tops.stream().map(Comment::getId).toList();
        Map<Long, List<Comment>> replies = comments.findByParentIdInOrderByIdAsc(ids).stream()
                .collect(Collectors.groupingBy(r -> r.getParent().getId()));
        Map<Long, ChangeRequest> requests = changeRequests.findByCommentIdIn(ids).stream()
                .collect(Collectors.toMap(cr -> cr.getComment().getId(), Function.identity()));
        return tops.stream()
                .map(c -> toResponse(c, requests.get(c.getId()), replies.getOrDefault(c.getId(), List.of())))
                .toList();
    }

    /** FR-8, FR-10: saves a comment with the exact time, the version, the author and an optional drawing. */
    @Transactional
    public CommentResponse add(FramoraPrincipal caller, Long projectId, Long versionId, CommentRequest request) {
        Project project = guard.project(caller, projectId);
        assertNotDelivered(project);
        VideoVersion version = videoService.requireVersion(caller, projectId, versionId);
        if (version.getStatus() != VideoStatus.READY || version.isPurged()) {
            throw ApiException.conflict("This version is not ready for comments yet.");
        }
        String text = TextSanitizer.cleanOrEmpty(request.text());
        if (text.isBlank()) {
            throw ApiException.badRequest("Please write a comment.");
        }

        Comment comment = new Comment();
        comment.setProject(project);
        comment.setVersion(version);
        comment.setAuthorType(caller.type());
        comment.setAuthorUserId(caller.userId());
        comment.setAuthorName(caller.displayName());
        comment.setText(text);
        comment.setTimestampMs(request.timestampMs());
        comment.setDrawingData(serializeDrawing(request.drawing()));
        comments.save(comment);

        notifications.notifyOtherSide(
                project,
                caller.type(),
                NotificationType.NEW_COMMENT,
                "New comment at " + TimeFormat.timestamp(request.timestampMs()) + ": " + shorten(text),
                comment.getId());

        CommentResponse response = toResponse(comment, null, List.of());
        realtime.publish(projectId, "comment.created", response);
        return response;
    }

    /** Saves a timestamped comment with an attached voice recording (and optional text / drawing). */
    @Transactional
    public CommentResponse addAudio(
            FramoraPrincipal caller,
            Long projectId,
            Long versionId,
            Long timestampMs,
            String rawText,
            String drawingJson,
            MultipartFile audio) {
        Project project = guard.project(caller, projectId);
        assertNotDelivered(project);
        VideoVersion version = videoService.requireVersion(caller, projectId, versionId);
        if (version.getStatus() != VideoStatus.READY || version.isPurged()) {
            throw ApiException.conflict("This version is not ready for comments yet.");
        }
        if (timestampMs == null || timestampMs < 0) {
            throw ApiException.badRequest("Please select a valid moment in the video.");
        }

        String text = TextSanitizer.cleanOrEmpty(rawText);
        if (text.length() > 4000) {
            throw ApiException.badRequest("The comment is too long.");
        }

        DrawingDto drawing = parseDrawingDto(drawingJson);
        Comment comment = new Comment();
        comment.setProject(project);
        comment.setVersion(version);
        comment.setAuthorType(caller.type());
        comment.setAuthorUserId(caller.userId());
        comment.setAuthorName(caller.displayName());
        comment.setText(text.isBlank() ? "Voice note" : text);
        comment.setTimestampMs(timestampMs);
        comment.setDrawingData(serializeDrawing(drawing));
        storeAudio(comment, projectId, audio);
        comments.save(comment);

        notifications.notifyOtherSide(
                project,
                caller.type(),
                NotificationType.NEW_COMMENT,
                "New voice note at " + TimeFormat.timestamp(timestampMs),
                comment.getId());

        CommentResponse response = toResponse(comment, null, List.of());
        realtime.publish(projectId, "comment.created", response);
        return response;
    }

    /** FR-9: a reply inside a thread. A reply to a reply lands in the same thread. */
    @Transactional
    public CommentResponse reply(FramoraPrincipal caller, Long projectId, Long commentId, ReplyRequest request) {
        Project project = guard.project(caller, projectId);
        assertNotDelivered(project);
        Comment target = comments
                .findByIdAndProjectId(commentId, projectId)
                .orElseThrow(() -> ApiException.notFound("Comment not found."));
        Comment root = target.getParent() != null ? target.getParent() : target;
        String text = TextSanitizer.cleanOrEmpty(request.text());
        if (text.isBlank()) {
            throw ApiException.badRequest("Please write a reply.");
        }

        Comment reply = new Comment();
        reply.setProject(project);
        reply.setVersion(root.getVersion());
        reply.setParent(root);
        reply.setAuthorType(caller.type());
        reply.setAuthorUserId(caller.userId());
        reply.setAuthorName(caller.displayName());
        reply.setText(text);
        comments.save(reply);

        notifications.notifyOtherSide(
                project, caller.type(), NotificationType.NEW_COMMENT, "New reply: " + shorten(text), reply.getId());

        CommentResponse response = toResponse(reply, null, List.of());
        realtime.publish(projectId, "comment.reply", response);
        return response;
    }

    /** Saves a voice-note reply inside an existing comment thread. */
    @Transactional
    public CommentResponse replyAudio(
            FramoraPrincipal caller, Long projectId, Long commentId, String rawText, MultipartFile audio) {
        Project project = guard.project(caller, projectId);
        assertNotDelivered(project);
        Comment target = comments
                .findByIdAndProjectId(commentId, projectId)
                .orElseThrow(() -> ApiException.notFound("Comment not found."));
        Comment root = target.getParent() != null ? target.getParent() : target;
        String text = TextSanitizer.cleanOrEmpty(rawText);
        if (text.length() > 4000) {
            throw ApiException.badRequest("The reply is too long.");
        }

        Comment reply = new Comment();
        reply.setProject(project);
        reply.setVersion(root.getVersion());
        reply.setParent(root);
        reply.setAuthorType(caller.type());
        reply.setAuthorUserId(caller.userId());
        reply.setAuthorName(caller.displayName());
        reply.setText(text.isBlank() ? "Voice reply" : text);
        storeAudio(reply, projectId, audio);
        comments.save(reply);

        notifications.notifyOtherSide(
                project, caller.type(), NotificationType.NEW_COMMENT, "New voice reply", reply.getId());

        CommentResponse response = toResponse(reply, null, List.of());
        realtime.publish(projectId, "comment.reply", response);
        return response;
    }

    @Transactional(readOnly = true)
    public FileTarget audio(FramoraPrincipal caller, Long projectId, Long commentId) {
        guard.project(caller, projectId);
        Comment c = comments
                .findByIdAndProjectId(commentId, projectId)
                .orElseThrow(() -> ApiException.notFound("Comment not found."));
        if (c.getAudioKey() == null) {
            throw ApiException.notFound("This comment has no audio recording.");
        }
        return new FileTarget(c.getAudioKey(), c.getAudioName(), c.getAudioContentType());
    }

    /** Builds the API object. Must be called inside a transaction (it touches lazy relations). */
    public CommentResponse toResponse(Comment c, ChangeRequest request, List<Comment> replies) {
        Long timestamp = c.getTimestampMs();
        ChangeRequestInfo info = request == null
                ? null
                : new ChangeRequestInfo(
                        request.getId(),
                        request.getStatus(),
                        request.getReopenedFrom() == null ? null : request.getReopenedFrom().getId(),
                        request.getResolvedAt());
        AttachmentInfo audio = c.getAudioKey() == null
                ? null
                : new AttachmentInfo(c.getAudioName(), c.getAudioSize() == null ? 0 : c.getAudioSize(), c.getAudioContentType());
        return new CommentResponse(
                c.getId(),
                c.getVersion().getId(),
                c.getParent() == null ? null : c.getParent().getId(),
                c.getAuthorType(),
                c.getAuthorName(),
                c.getText(),
                timestamp,
                timestamp == null ? null : TimeFormat.timestamp(timestamp),
                parseDrawing(c.getDrawingData()),
                audio,
                info,
                replies.stream().map(r -> toResponse(r, null, List.of())).toList(),
                c.getCreatedAt());
    }

    // ------------------------------------------------------------------ audio & drawing helpers

    private void storeAudio(Comment comment, Long projectId, MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw ApiException.badRequest("Please record or choose an audio file.");
        }
        if (file.getSize() > props.limits().maxAttachmentBytes()) {
            throw ApiException.payloadTooLarge("The audio recording is larger than 25 MB.");
        }
        String name = FileNames.safe(file.getOriginalFilename());
        String contentType = AUDIO_TYPES.get(FileNames.extension(name));
        if (contentType == null) {
            throw ApiException.badRequest("That audio format is not supported. Please record again or choose another file.");
        }
        String key = "projects/%d/comment-audio/%s/%s".formatted(projectId, UUID.randomUUID(), name);
        try (InputStream in = file.getInputStream()) {
            storage.put(key, in, file.getSize(), contentType);
        } catch (IOException | RuntimeException e) {
            log.error("Could not store comment audio for project {}", projectId, e);
            throw ApiException.internal("Audio upload failed. Please try again.");
        }
        comment.setAudioKey(key);
        comment.setAudioName(name);
        comment.setAudioSize(file.getSize());
        comment.setAudioContentType(contentType);
    }

    private DrawingDto parseDrawingDto(String drawingJson) {
        if (drawingJson == null || drawingJson.isBlank()) {
            return null;
        }
        try {
            DrawingDto dto = objectMapper.readValue(drawingJson, DrawingDto.class);
            Set<ConstraintViolation<DrawingDto>> violations = validator.validate(dto);
            if (!violations.isEmpty()) {
                throw ApiException.badRequest("Could not save your drawing. Please try drawing again.");
            }
            return dto;
        } catch (JsonProcessingException e) {
            throw ApiException.badRequest("Could not save your drawing. Please try drawing again.");
        }
    }

    /** Checks the shape of the drawing and stores it as JSON text. */
    private String serializeDrawing(DrawingDto drawing) {
        if (drawing == null) {
            return null;
        }
        int points = drawing.points().size();
        if ((drawing.tool() == DrawingTool.ARROW || drawing.tool() == DrawingTool.RECTANGLE) && points != 2) {
            throw ApiException.badRequest("An arrow or a rectangle needs exactly two points.");
        }
        if (drawing.tool() == DrawingTool.FREEHAND && points < 2) {
            throw ApiException.badRequest("A freehand drawing needs at least two points.");
        }
        Map<String, Object> json = new LinkedHashMap<>();
        json.put("tool", drawing.tool().name());
        json.put("color", drawing.color() != null ? drawing.color() : DEFAULT_COLOR);
        json.put("strokeWidth", drawing.strokeWidth() != null ? drawing.strokeWidth() : DEFAULT_STROKE);
        json.put("points", drawing.points());
        try {
            return objectMapper.writeValueAsString(json);
        } catch (JsonProcessingException e) {
            throw ApiException.badRequest("The drawing could not be saved. Please try again.");
        }
    }

    private JsonNode parseDrawing(String stored) {
        if (stored == null || stored.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readTree(stored);
        } catch (JsonProcessingException e) {
            log.warn("Stored drawing is not valid JSON, ignoring it");
            return null;
        }
    }

    private void assertNotDelivered(Project project) {
        if (project.getStatus() == com.framora.domain.ProjectStatus.PAID
                || project.getStatus() == com.framora.domain.ProjectStatus.DELIVERED) {
            throw ApiException.conflict("This project has been delivered. Please use the chat or start a new project.");
        }
    }

    private String shorten(String text) {
        return text.length() <= 120 ? text : text.substring(0, 117) + "...";
    }
}
