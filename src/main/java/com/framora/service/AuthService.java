package com.framora.service;

import com.framora.domain.ActorType;
import com.framora.domain.RevokedToken;
import com.framora.domain.Role;
import com.framora.domain.User;
import com.framora.repository.ProjectRepository;
import com.framora.repository.RevokedTokenRepository;
import com.framora.repository.UserRepository;
import com.framora.security.FramoraPrincipal;
import com.framora.security.JwtService;
import com.framora.security.LoginThrottle;
import com.framora.util.TextSanitizer;
import com.framora.web.dto.Dtos.AuthResponse;
import com.framora.web.dto.Dtos.LoginRequest;
import com.framora.web.dto.Dtos.RegisterRequest;
import com.framora.web.dto.Dtos.SessionResponse;
import com.framora.web.dto.Dtos.UserResponse;
import com.framora.web.error.ApiException;
import java.util.Locale;
import java.util.Optional;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** FR-1 and FR-2: editor registration, login, logout and session refresh. */
@Service
public class AuthService {

    private final UserRepository users;
    private final ProjectRepository projects;
    private final PasswordEncoder encoder;
    private final JwtService jwt;
    private final RevokedTokenRepository revokedTokens;
    private final LoginThrottle throttle;

    /** Compared against when the email is unknown, so response time does not reveal which emails exist. */
    private final String dummyHash;

    public AuthService(
            UserRepository users,
            ProjectRepository projects,
            PasswordEncoder encoder,
            JwtService jwt,
            RevokedTokenRepository revokedTokens,
            LoginThrottle throttle) {
        this.users = users;
        this.projects = projects;
        this.encoder = encoder;
        this.jwt = jwt;
        this.revokedTokens = revokedTokens;
        this.throttle = throttle;
        this.dummyHash = encoder.encode("framora-dummy-password");
    }

    @Transactional
    public AuthResponse register(RegisterRequest request) {
        String email = normalize(request.email());
        String name = TextSanitizer.cleanOrEmpty(request.name());
        if (name.isBlank()) {
            throw ApiException.badRequest("Please enter your name.");
        }
        if (users.existsByEmailIgnoreCase(email)) {
            throw ApiException.conflict("An account with this email already exists.");
        }
        User user = new User();
        user.setName(name);
        user.setEmail(email);
        user.setPasswordHash(encoder.encode(request.password()));
        user.setRole(Role.EDITOR);
        users.save(user);
        return issue(user);
    }

    @Transactional
    public AuthResponse login(LoginRequest request) {
        String email = normalize(request.email());
        if (throttle.isBlocked(email)) {
            throw ApiException.tooManyRequests("Too many failed attempts. Please wait a few minutes and try again.");
        }
        Optional<User> found = users.findByEmailIgnoreCase(email);
        String hash = found.map(User::getPasswordHash).orElse(dummyHash);
        boolean passwordOk = encoder.matches(request.password(), hash);
        if (found.isEmpty() || !passwordOk) {
            throttle.recordFailure(email);
            throw ApiException.unauthorized("Email or password is incorrect.");
        }
        if (!found.get().isEnabled()) {
            throw ApiException.forbidden("This account has been disabled.");
        }
        throttle.reset(email);
        return issue(found.get());
    }

    /** Logout: the token id is blacklisted until the token would have expired anyway. */
    @Transactional
    public void logout(FramoraPrincipal caller) {
        requireAccount(caller);
        revokedTokens.save(new RevokedToken(caller.jti(), caller.tokenExpiry()));
    }

    /** Sliding session: swaps a valid token for a new one and retires the old one. */
    @Transactional
    public AuthResponse refresh(FramoraPrincipal caller) {
        requireAccount(caller);
        User user = users.findById(caller.userId())
                .orElseThrow(() -> ApiException.unauthorized("Your session has expired. Please log in again."));
        revokedTokens.save(new RevokedToken(caller.jti(), caller.tokenExpiry()));
        return issue(user);
    }

    @Transactional(readOnly = true)
    public SessionResponse session(FramoraPrincipal caller) {
        if (caller.type() == ActorType.CLIENT) {
            String title = projects.findById(caller.projectId())
                    .map(p -> p.getTitle())
                    .orElse(null);
            return new SessionResponse(ActorType.CLIENT, null, caller.projectId(), title, caller.displayName());
        }
        User user = users.findById(caller.userId())
                .orElseThrow(() -> ApiException.unauthorized("Your session has expired. Please log in again."));
        return new SessionResponse(ActorType.EDITOR, UserResponse.of(user), null, null, user.getName());
    }

    private AuthResponse issue(User user) {
        JwtService.IssuedToken token = jwt.issue(user);
        return new AuthResponse(token.token(), token.expiresAt(), UserResponse.of(user));
    }

    private void requireAccount(FramoraPrincipal caller) {
        if (caller.type() != ActorType.EDITOR || caller.jti() == null) {
            throw ApiException.forbidden("Only logged-in accounts can do that.");
        }
    }

    private String normalize(String email) {
        return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
    }
}
