package com.framora.service;

import com.framora.domain.ActorType;
import com.framora.domain.Notification;
import com.framora.domain.NotificationType;
import com.framora.domain.Project;
import com.framora.repository.NotificationRepository;
import com.framora.security.AccessGuard;
import com.framora.security.FramoraPrincipal;
import com.framora.web.dto.Dtos.NotificationResponse;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** FR-27: in-app notifications for new messages, comments and status changes. */
@Service
@RequiredArgsConstructor
public class NotificationService {

    private static final int MAX_LIMIT = 100;

    private final NotificationRepository notifications;
    private final AccessGuard guard;

    /** Must be called inside a transaction, because it reads the project's editor. */
    @Transactional
    public void notifyEditor(Project project, NotificationType type, String text, Long refId) {
        save(project.getId(), ActorType.EDITOR, project.getEditor().getId(), type, text, refId);
    }

    @Transactional
    public void notifyClient(Project project, NotificationType type, String text, Long refId) {
        save(project.getId(), ActorType.CLIENT, null, type, text, refId);
    }

    /** Tells the other side of the conversation, based on who did something. */
    @Transactional
    public void notifyOtherSide(Project project, ActorType actor, NotificationType type, String text, Long refId) {
        if (actor == ActorType.CLIENT) {
            notifyEditor(project, type, text, refId);
        } else {
            notifyClient(project, type, text, refId);
        }
    }

    @Transactional(readOnly = true)
    public List<NotificationResponse> list(FramoraPrincipal caller, Long projectId, boolean unreadOnly, int limit) {
        guard.project(caller, projectId);
        PageRequest page = PageRequest.of(0, clamp(limit));
        List<Notification> rows = unreadOnly
                ? notifications.findByProjectIdAndRecipientTypeAndSeenFalseOrderByIdDesc(
                        projectId, caller.type(), page)
                : notifications.findByProjectIdAndRecipientTypeOrderByIdDesc(projectId, caller.type(), page);
        return rows.stream().map(this::toResponse).toList();
    }

    /** All notifications of an editor across their projects. */
    @Transactional(readOnly = true)
    public List<NotificationResponse> listForEditor(FramoraPrincipal caller, int limit) {
        guard.requireEditor(caller);
        return notifications
                .findByRecipientUserIdOrderByIdDesc(caller.userId(), PageRequest.of(0, clamp(limit)))
                .stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional
    public int markAllSeen(FramoraPrincipal caller, Long projectId) {
        guard.project(caller, projectId);
        return notifications.markAllSeen(projectId, caller.type());
    }

    @Transactional(readOnly = true)
    public long unreadCount(FramoraPrincipal caller, Long projectId) {
        guard.project(caller, projectId);
        return notifications.countByProjectIdAndRecipientTypeAndSeenFalse(projectId, caller.type());
    }

    private void save(
            Long projectId, ActorType recipient, Long userId, NotificationType type, String text, Long refId) {
        Notification n = new Notification();
        n.setProjectId(projectId);
        n.setRecipientType(recipient);
        n.setRecipientUserId(userId);
        n.setType(type);
        n.setText(text.length() > 300 ? text.substring(0, 300) : text);
        n.setRefId(refId);
        notifications.save(n);
    }

    private NotificationResponse toResponse(Notification n) {
        return new NotificationResponse(
                n.getId(), n.getProjectId(), n.getType(), n.getText(), n.getRefId(), n.isSeen(), n.getCreatedAt());
    }

    private int clamp(int limit) {
        return Math.max(1, Math.min(limit, MAX_LIMIT));
    }
}
