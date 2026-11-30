package com.framora.service;

import com.framora.web.dto.Dtos.RealtimeEvent;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * FR-12: pushes events over WebSocket. {@code /topic/projects/{id}} reaches the editor and the client of
 * the project, {@code /topic/projects/{id}/editor} only the editor. Inside a transaction the event is sent
 * after the commit, so nobody sees data that was rolled back. A failed send never fails the request.
 * Editor private notes are never pushed.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RealtimeService {

    private final SimpMessagingTemplate template;

    public void publish(Long projectId, String type, Object payload) {
        send("/topic/projects/" + projectId, type, payload);
    }

    public void publishToEditor(Long projectId, String type, Object payload) {
        send("/topic/projects/" + projectId + "/editor", type, payload);
    }

    private void send(String destination, String type, Object payload) {
        RealtimeEvent event = new RealtimeEvent(type, payload, Instant.now());
        Runnable task = () -> {
            try {
                template.convertAndSend(destination, event);
            } catch (RuntimeException e) {
                log.warn("Could not push {} to {}: {}", type, destination, e.getMessage());
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    task.run();
                }
            });
        } else {
            task.run();
        }
    }
}
