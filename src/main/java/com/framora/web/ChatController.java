package com.framora.web;

import com.framora.security.FramoraPrincipal;
import com.framora.service.ChatService;
import com.framora.service.FileTarget;
import com.framora.web.dto.Dtos.MessageResponse;
import com.framora.web.dto.Dtos.PageResponse;
import com.framora.web.dto.Dtos.PinRequest;
import com.framora.web.dto.Dtos.PostMessageRequest;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** FR-11, FR-13, FR-26: chat messages, reference files and pinned messages. */
@RestController
@RequestMapping("/api/projects/{projectId}/messages")
@RequiredArgsConstructor
public class ChatController {

    private final ChatService chat;
    private final FileResponder files;

    /** Newest first. Without {@code commentId} this is the general chat, otherwise one timestamp thread. */
    @GetMapping
    public PageResponse<MessageResponse> list(
            @AuthenticationPrincipal FramoraPrincipal caller,
            @PathVariable Long projectId,
            @RequestParam(required = false) Long commentId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        return chat.list(caller, projectId, commentId, page, size);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public MessageResponse post(
            @AuthenticationPrincipal FramoraPrincipal caller,
            @PathVariable Long projectId,
            @Valid @RequestBody PostMessageRequest request) {
        return chat.post(caller, projectId, request);
    }

    /** Message with a reference file: multipart form data with {@code file} and optional {@code text}, {@code commentId}. */
    @PostMapping(value = "/attachment", consumes = "multipart/form-data")
    @ResponseStatus(HttpStatus.CREATED)
    public MessageResponse postWithAttachment(
            @AuthenticationPrincipal FramoraPrincipal caller,
            @PathVariable Long projectId,
            @RequestParam("file") MultipartFile file,
            @RequestParam(required = false) String text,
            @RequestParam(required = false) Long commentId) {
        return chat.postWithAttachment(caller, projectId, commentId, text, file);
    }

    @GetMapping("/pinned")
    public List<MessageResponse> pinned(@AuthenticationPrincipal FramoraPrincipal caller, @PathVariable Long projectId) {
        return chat.pinned(caller, projectId);
    }

    @PatchMapping("/{messageId}/pin")
    public MessageResponse pin(
            @AuthenticationPrincipal FramoraPrincipal caller,
            @PathVariable Long projectId,
            @PathVariable Long messageId,
            @Valid @RequestBody PinRequest request) {
        return chat.pin(caller, projectId, messageId, request.pinned());
    }

    /** Images and audio open inline, every other file type downloads. */
    @GetMapping("/{messageId}/attachment")
    public ResponseEntity<?> attachment(
            @AuthenticationPrincipal FramoraPrincipal caller, @PathVariable Long projectId, @PathVariable Long messageId) {
        FileTarget target = chat.attachment(caller, projectId, messageId);
        boolean asAttachment = !target.contentType().startsWith("image/") && !target.contentType().startsWith("audio/");
        return files.serve(target, asAttachment);
    }
}
