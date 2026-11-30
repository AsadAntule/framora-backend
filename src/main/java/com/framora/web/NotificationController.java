package com.framora.web;

import com.framora.security.FramoraPrincipal;
import com.framora.service.NotificationService;
import com.framora.web.dto.Dtos.NotificationResponse;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** FR-27: in-app notifications. */
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class NotificationController {

    private final NotificationService notifications;

    /** Notifications of the caller for one project (editor or client). */
    @GetMapping("/projects/{projectId}/notifications")
    public List<NotificationResponse> list(
            @AuthenticationPrincipal FramoraPrincipal caller,
            @PathVariable Long projectId,
            @RequestParam(defaultValue = "false") boolean unreadOnly,
            @RequestParam(defaultValue = "50") int limit) {
        return notifications.list(caller, projectId, unreadOnly, limit);
    }

    @GetMapping("/projects/{projectId}/notifications/unread-count")
    public Map<String, Long> unreadCount(@AuthenticationPrincipal FramoraPrincipal caller, @PathVariable Long projectId) {
        return Map.of("unread", notifications.unreadCount(caller, projectId));
    }

    @PostMapping("/projects/{projectId}/notifications/seen")
    public Map<String, Integer> markSeen(@AuthenticationPrincipal FramoraPrincipal caller, @PathVariable Long projectId) {
        return Map.of("updated", notifications.markAllSeen(caller, projectId));
    }

    /** Everything for the editor across all projects, newest first. */
    @GetMapping("/notifications")
    public List<NotificationResponse> listAll(
            @AuthenticationPrincipal FramoraPrincipal caller, @RequestParam(defaultValue = "50") int limit) {
        return notifications.listForEditor(caller, limit);
    }
}
