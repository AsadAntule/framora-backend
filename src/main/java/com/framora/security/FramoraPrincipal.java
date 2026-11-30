package com.framora.security;

import com.framora.domain.ActorType;
import com.framora.domain.Role;
import java.time.Instant;

/**
 * The caller of a request. Either a logged-in editor/admin (JWT) or a client who opened a review
 * link. A client principal is bound to exactly one project (SRS 5.3).
 *
 * @param role        role of the account, null for clients
 * @param userId      account id, null for clients
 * @param projectId   project of the review link, null for editors
 * @param jti         JWT id, used for logout, null for clients
 * @param tokenExpiry when the JWT expires, null for clients
 */
public record FramoraPrincipal(
        ActorType type,
        Role role,
        Long userId,
        String displayName,
        Long projectId,
        String jti,
        Instant tokenExpiry) {

    public boolean isEditor() {
        return type == ActorType.EDITOR && role == Role.EDITOR;
    }

    public boolean isAdmin() {
        return type == ActorType.EDITOR && role == Role.ADMIN;
    }

    public boolean isClient() {
        return type == ActorType.CLIENT;
    }
}
