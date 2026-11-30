package com.framora.service;

import com.framora.domain.PrivateNote;
import com.framora.repository.PrivateNoteRepository;
import com.framora.security.AccessGuard;
import com.framora.security.FramoraPrincipal;
import com.framora.util.TextSanitizer;
import com.framora.web.dto.Dtos.NoteRequest;
import com.framora.web.dto.Dtos.NoteResponse;
import com.framora.web.error.ApiException;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * FR-25: private notes of the editor. Every method demands an editor, so a client can never read them,
 * and nothing here is ever pushed over WebSocket.
 */
@Service
@RequiredArgsConstructor
public class NoteService {

    private final PrivateNoteRepository notes;
    private final AccessGuard guard;

    @Transactional(readOnly = true)
    public List<NoteResponse> list(FramoraPrincipal caller, Long projectId) {
        guard.editorProject(caller, projectId);
        return notes.findByProjectIdOrderByIdDesc(projectId).stream().map(this::toResponse).toList();
    }

    @Transactional
    public NoteResponse create(FramoraPrincipal caller, Long projectId, NoteRequest request) {
        guard.editorProject(caller, projectId);
        String text = clean(request.text());
        PrivateNote note = new PrivateNote();
        note.setProjectId(projectId);
        note.setAuthorUserId(caller.userId());
        note.setText(text);
        notes.save(note);
        return toResponse(note);
    }

    @Transactional
    public NoteResponse update(FramoraPrincipal caller, Long projectId, Long noteId, NoteRequest request) {
        guard.editorProject(caller, projectId);
        PrivateNote note = require(projectId, noteId);
        note.setText(clean(request.text()));
        note.setUpdatedAt(Instant.now());
        return toResponse(note);
    }

    @Transactional
    public void delete(FramoraPrincipal caller, Long projectId, Long noteId) {
        guard.editorProject(caller, projectId);
        notes.delete(require(projectId, noteId));
    }

    private PrivateNote require(Long projectId, Long noteId) {
        return notes.findByIdAndProjectId(noteId, projectId)
                .orElseThrow(() -> ApiException.notFound("Note not found."));
    }

    private String clean(String text) {
        String cleaned = TextSanitizer.cleanOrEmpty(text);
        if (cleaned.isBlank()) {
            throw ApiException.badRequest("Please write a note.");
        }
        return cleaned;
    }

    private NoteResponse toResponse(PrivateNote n) {
        return new NoteResponse(n.getId(), n.getText(), n.getCreatedAt(), n.getUpdatedAt());
    }
}
