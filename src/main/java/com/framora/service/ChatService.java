package com.framora.service;

import com.framora.config.AppProperties;
import com.framora.domain.Comment;
import com.framora.domain.Message;
import com.framora.domain.MessageMode;
import com.framora.domain.NotificationType;
import com.framora.domain.Project;
import com.framora.repository.CommentRepository;
import com.framora.repository.MessageRepository;
import com.framora.security.AccessGuard;
import com.framora.security.FramoraPrincipal;
import com.framora.storage.StorageService;
import com.framora.util.FileNames;
import com.framora.util.TextSanitizer;
import com.framora.web.dto.Dtos.AttachmentInfo;
import com.framora.web.dto.Dtos.MessageResponse;
import com.framora.web.dto.Dtos.PageResponse;
import com.framora.web.dto.Dtos.PostMessageRequest;
import com.framora.web.error.ApiException;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/**
 * FR-11, FR-12, FR-13, FR-26: the general project chat and timestamp threads, reference file
 * attachments and pinned messages. New messages are pushed over WebSocket after the commit.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ChatService {

    private static final int MAX_PAGE_SIZE = 100;

    /** Reference files only. Anything that a browser could run as a page or script is not allowed. */
    private static final Map<String, String> ATTACHMENT_TYPES = Map.ofEntries(
            Map.entry("png", "image/png"),
            Map.entry("jpg", "image/jpeg"),
            Map.entry("jpeg", "image/jpeg"),
            Map.entry("gif", "image/gif"),
            Map.entry("webp", "image/webp"),
            Map.entry("pdf", "application/pdf"),
            Map.entry("txt", "text/plain"),
            Map.entry("csv", "text/csv"),
            Map.entry("doc", "application/msword"),
            Map.entry("docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
            Map.entry("xls", "application/vnd.ms-excel"),
            Map.entry("xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
            Map.entry("ppt", "application/vnd.ms-powerpoint"),
            Map.entry("pptx", "application/vnd.openxmlformats-officedocument.presentationml.presentation"),
            Map.entry("zip", "application/zip"),
            Map.entry("mp3", "audio/mpeg"),
            Map.entry("wav", "audio/wav"),
            Map.entry("webm", "audio/webm"),
            Map.entry("ogg", "audio/ogg"),
            Map.entry("m4a", "audio/mp4"),
            Map.entry("aac", "audio/aac"),
            Map.entry("mp4", "video/mp4"),
            Map.entry("mov", "video/quicktime"));

    private final MessageRepository messages;
    private final CommentRepository comments;
    private final AccessGuard guard;
    private final NotificationService notifications;
    private final RealtimeService realtime;
    private final StorageService storage;
    private final AppProperties props;

    /** FR-11: text message. With a commentId it belongs to that timestamp thread, otherwise to the general chat. */
    @Transactional
    public MessageResponse post(FramoraPrincipal caller, Long projectId, PostMessageRequest request) {
        return save(caller, projectId, request.commentId(), request.text(), null);
    }

    /** FR-13: message with a reference file (and an optional text). */
    @Transactional
    public MessageResponse postWithAttachment(
            FramoraPrincipal caller, Long projectId, Long commentId, String text, MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw ApiException.badRequest("Please choose a file to attach.");
        }
        if (file.getSize() > props.limits().maxAttachmentBytes()) {
            throw ApiException.payloadTooLarge("The file is larger than 25 MB. Please attach a smaller file.");
        }
        return save(caller, projectId, commentId, text, file);
    }

    private MessageResponse save(FramoraPrincipal caller, Long projectId, Long commentId, String rawText, MultipartFile file) {
        Project project = guard.project(caller, projectId);
        String text = TextSanitizer.cleanOrEmpty(rawText);
        if (text.isBlank() && file == null) {
            throw ApiException.badRequest("Please write a message.");
        }
        if (text.length() > 4000) {
            throw ApiException.badRequest("The message is too long.");
        }

        Message message = new Message();
        message.setProject(project);
        message.setSenderType(caller.type());
        message.setSenderUserId(caller.userId());
        message.setSenderName(caller.displayName());
        message.setText(text.isBlank() ? null : text);

        if (commentId != null) {
            Comment comment = comments
                    .findByIdAndProjectId(commentId, projectId)
                    .orElseThrow(() -> ApiException.notFound("Comment not found."));
            message.setComment(comment.getParent() != null ? comment.getParent() : comment);
            message.setMode(MessageMode.TIMESTAMP);
        } else {
            message.setMode(MessageMode.GENERAL);
        }

        if (file != null) {
            storeAttachment(message, projectId, file);
        }
        messages.save(message);

        String preview = text.isBlank() ? "Sent a file: " + message.getAttachmentName() : text;
        notifications.notifyOtherSide(
                project,
                caller.type(),
                NotificationType.NEW_MESSAGE,
                caller.displayName() + ": " + (preview.length() > 120 ? preview.substring(0, 117) + "..." : preview),
                message.getId());

        MessageResponse response = toResponse(message);
        realtime.publish(projectId, "message.created", response);
        return response;
    }

    private void storeAttachment(Message message, Long projectId, MultipartFile file) {
        String name = FileNames.safe(file.getOriginalFilename());
        String contentType = ATTACHMENT_TYPES.get(FileNames.extension(name));
        if (contentType == null) {
            throw ApiException.badRequest(
                    "This file type cannot be attached. Please use an image, PDF, document, audio or video file.");
        }
        String key = "projects/%d/attachments/%s/%s".formatted(projectId, UUID.randomUUID(), name);
        try (InputStream in = file.getInputStream()) {
            storage.put(key, in, file.getSize(), contentType);
        } catch (IOException | RuntimeException e) {
            log.error("Could not store attachment for project {}", projectId, e);
            throw ApiException.internal("Upload failed. Please check your connection and try again.");
        }
        message.setAttachmentKey(key);
        message.setAttachmentName(name);
        message.setAttachmentSize(file.getSize());
        message.setAttachmentContentType(contentType);
    }

    /**
     * Newest messages first. {@code commentId} null gives the general chat, otherwise the thread of
     * that comment.
     */
    @Transactional(readOnly = true)
    public PageResponse<MessageResponse> list(
            FramoraPrincipal caller, Long projectId, Long commentId, int page, int size) {
        guard.project(caller, projectId);
        PageRequest paging = PageRequest.of(
                Math.max(0, page), Math.max(1, Math.min(size, MAX_PAGE_SIZE)), Sort.by(Sort.Direction.DESC, "id"));
        Page<Message> result;
        if (commentId != null) {
            Comment comment = comments
                    .findByIdAndProjectId(commentId, projectId)
                    .orElseThrow(() -> ApiException.notFound("Comment not found."));
            Long rootId = comment.getParent() != null ? comment.getParent().getId() : comment.getId();
            result = messages.findByCommentId(rootId, paging);
        } else {
            result = messages.findByProjectIdAndMode(projectId, MessageMode.GENERAL, paging);
        }
        return PageResponse.of(result, result.getContent().stream().map(this::toResponse).toList());
    }

    /** FR-26. */
    @Transactional(readOnly = true)
    public List<MessageResponse> pinned(FramoraPrincipal caller, Long projectId) {
        guard.project(caller, projectId);
        return messages.findByProjectIdAndPinnedTrueOrderByCreatedAtDesc(projectId).stream()
                .map(this::toResponse)
                .toList();
    }

    /** FR-26: editor and client may pin or unpin an important message. */
    @Transactional
    public MessageResponse pin(FramoraPrincipal caller, Long projectId, Long messageId, boolean pinned) {
        guard.project(caller, projectId);
        Message message = messages
                .findByIdAndProjectId(messageId, projectId)
                .orElseThrow(() -> ApiException.notFound("Message not found."));
        message.setPinned(pinned);
        MessageResponse response = toResponse(message);
        realtime.publish(projectId, "message.updated", response);
        return response;
    }

    @Transactional(readOnly = true)
    public FileTarget attachment(FramoraPrincipal caller, Long projectId, Long messageId) {
        guard.project(caller, projectId);
        Message message = messages
                .findByIdAndProjectId(messageId, projectId)
                .orElseThrow(() -> ApiException.notFound("Message not found."));
        if (message.getAttachmentKey() == null) {
            throw ApiException.notFound("This message has no attachment.");
        }
        return new FileTarget(
                message.getAttachmentKey(), message.getAttachmentName(), message.getAttachmentContentType());
    }

    /** Builds the API object. Must be called inside a transaction (it touches lazy relations). */
    public MessageResponse toResponse(Message m) {
        AttachmentInfo attachment = m.getAttachmentKey() == null
                ? null
                : new AttachmentInfo(m.getAttachmentName(), m.getAttachmentSize() == null ? 0 : m.getAttachmentSize(), m.getAttachmentContentType());
        return new MessageResponse(
                m.getId(),
                m.getMode(),
                m.getComment() == null ? null : m.getComment().getId(),
                m.getSenderType(),
                m.getSenderName(),
                m.getText(),
                m.isPinned(),
                attachment,
                m.getCreatedAt());
    }
}
