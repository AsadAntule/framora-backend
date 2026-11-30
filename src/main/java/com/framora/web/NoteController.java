package com.framora.web;

import com.framora.security.FramoraPrincipal;
import com.framora.service.NoteService;
import com.framora.web.dto.Dtos.NoteRequest;
import com.framora.web.dto.Dtos.NoteResponse;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** FR-25: editor private notes. Editors only. */
@RestController
@RequestMapping("/api/projects/{projectId}/notes")
@RequiredArgsConstructor
public class NoteController {

    private final NoteService notes;

    @GetMapping
    public List<NoteResponse> list(@AuthenticationPrincipal FramoraPrincipal caller, @PathVariable Long projectId) {
        return notes.list(caller, projectId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public NoteResponse create(
            @AuthenticationPrincipal FramoraPrincipal caller,
            @PathVariable Long projectId,
            @Valid @RequestBody NoteRequest request) {
        return notes.create(caller, projectId, request);
    }

    @PutMapping("/{noteId}")
    public NoteResponse update(
            @AuthenticationPrincipal FramoraPrincipal caller,
            @PathVariable Long projectId,
            @PathVariable Long noteId,
            @Valid @RequestBody NoteRequest request) {
        return notes.update(caller, projectId, noteId, request);
    }

    @DeleteMapping("/{noteId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(
            @AuthenticationPrincipal FramoraPrincipal caller, @PathVariable Long projectId, @PathVariable Long noteId) {
        notes.delete(caller, projectId, noteId);
    }
}
