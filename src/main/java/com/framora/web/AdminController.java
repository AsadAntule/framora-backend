package com.framora.web;

import com.framora.security.FramoraPrincipal;
import com.framora.service.AdminService;
import com.framora.web.dto.Dtos.AdminStatsResponse;
import com.framora.web.dto.Dtos.SetEnabledRequest;
import com.framora.web.dto.Dtos.UserResponse;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Administrator: maintain users and monitor the system. */
@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminController {

    private final AdminService admin;

    @GetMapping("/users")
    public List<UserResponse> users(@AuthenticationPrincipal FramoraPrincipal caller) {
        return admin.listUsers(caller);
    }

    @PatchMapping("/users/{userId}/enabled")
    public UserResponse setEnabled(
            @AuthenticationPrincipal FramoraPrincipal caller,
            @PathVariable Long userId,
            @Valid @RequestBody SetEnabledRequest request) {
        return admin.setEnabled(caller, userId, Boolean.TRUE.equals(request.enabled()));
    }

    @GetMapping("/stats")
    public AdminStatsResponse stats(@AuthenticationPrincipal FramoraPrincipal caller) {
        return admin.stats(caller);
    }
}
