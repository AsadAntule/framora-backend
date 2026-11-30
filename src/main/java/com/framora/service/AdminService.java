package com.framora.service;

import com.framora.domain.Role;
import com.framora.domain.User;
import com.framora.repository.ApprovalRepository;
import com.framora.repository.ProjectRepository;
import com.framora.repository.UserRepository;
import com.framora.repository.VideoVersionRepository;
import com.framora.security.FramoraPrincipal;
import com.framora.web.dto.Dtos.AdminStatsResponse;
import com.framora.web.dto.Dtos.UserResponse;
import com.framora.web.error.ApiException;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The administrator maintains users and monitors the system (SRS 2.3). No access to project content. */
@Service
@RequiredArgsConstructor
public class AdminService {

    private final UserRepository users;
    private final ProjectRepository projects;
    private final VideoVersionRepository versions;
    private final ApprovalRepository approvals;

    @Transactional(readOnly = true)
    public List<UserResponse> listUsers(FramoraPrincipal caller) {
        requireAdmin(caller);
        return users.findAll(Sort.by("id")).stream().map(UserResponse::of).toList();
    }

    @Transactional
    public UserResponse setEnabled(FramoraPrincipal caller, Long userId, boolean enabled) {
        requireAdmin(caller);
        if (caller.userId().equals(userId)) {
            throw ApiException.badRequest("You cannot disable your own account.");
        }
        User user = users.findById(userId).orElseThrow(() -> ApiException.notFound("User not found."));
        if (user.getRole() == Role.ADMIN && !enabled) {
            throw ApiException.badRequest("Administrator accounts cannot be disabled here.");
        }
        user.setEnabled(enabled);
        return UserResponse.of(user);
    }

    @Transactional(readOnly = true)
    public AdminStatsResponse stats(FramoraPrincipal caller) {
        requireAdmin(caller);
        return new AdminStatsResponse(
                users.count(),
                users.countByRole(Role.EDITOR),
                projects.countByDeletedAtIsNull(),
                versions.count(),
                versions.totalStoredBytes(),
                approvals.count());
    }

    private void requireAdmin(FramoraPrincipal caller) {
        if (!caller.isAdmin()) {
            throw ApiException.forbidden("Only an administrator can do that.");
        }
    }
}
