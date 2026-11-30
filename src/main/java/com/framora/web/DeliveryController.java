package com.framora.web;

import com.framora.security.FramoraPrincipal;
import com.framora.service.ApprovalService;
import com.framora.service.FinalService;
import com.framora.web.dto.Dtos.ApprovalResponse;
import com.framora.web.dto.Dtos.ApproveRequest;
import com.framora.web.dto.Dtos.FinalStatusResponse;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** FR-19, FR-20 (approval) and FR-23 (final download). */
@RestController
@RequestMapping("/api/projects/{projectId}")
@RequiredArgsConstructor
public class DeliveryController {

    private final ApprovalService approvals;
    private final FinalService finals;
    private final FileResponder files;

    /** The client approves a version as final. Body: {"confirm": true}. */
    @PostMapping("/versions/{versionId}/approve")
    @ResponseStatus(HttpStatus.CREATED)
    public ApprovalResponse approve(
            @AuthenticationPrincipal FramoraPrincipal caller,
            @PathVariable Long projectId,
            @PathVariable Long versionId,
            @Valid @RequestBody ApproveRequest request) {
        return approvals.approve(caller, projectId, versionId, Boolean.TRUE.equals(request.confirm()));
    }

    /** Permanent approval history. There is deliberately no update or delete endpoint. */
    @GetMapping("/approvals")
    public List<ApprovalResponse> history(@AuthenticationPrincipal FramoraPrincipal caller, @PathVariable Long projectId) {
        return approvals.history(caller, projectId);
    }

    /** Whether the project is approved, paid and downloadable. The server decides, not the browser. */
    @GetMapping("/final")
    public FinalStatusResponse status(@AuthenticationPrincipal FramoraPrincipal caller, @PathVariable Long projectId) {
        return finals.status(caller, projectId);
    }

    /** Releases the final video to the client in their chosen format, after approval and verified payment. */
    @GetMapping("/final/download")
    public ResponseEntity<?> download(
            @AuthenticationPrincipal FramoraPrincipal caller,
            @PathVariable Long projectId,
            @RequestParam(defaultValue = "original") String format) {
        return files.serve(finals.download(caller, projectId, format), true);
    }
}
