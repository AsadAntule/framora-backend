package com.framora.security;

import com.framora.domain.ActorType;
import com.framora.domain.User;
import com.framora.repository.RevokedTokenRepository;
import com.framora.repository.UserRepository;
import com.framora.service.ReviewLinkService;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.stereotype.Service;

/**
 * Turns an editor JWT, a client review token or an editor media token into an {@link Authentication}.
 * Shared by the HTTP filter and the WebSocket (STOMP) interceptor, so both enforce the same rules.
 */
@Service
@RequiredArgsConstructor
public class TokenAuthenticator {

    private final JwtService jwtService;
    private final UserRepository users;
    private final RevokedTokenRepository revokedTokens;
    private final ReviewLinkService reviewLinks;

    /**
     * The bearer token wins, then the review token, then the media token. Nothing sent means an
     * anonymous caller. A media token is only honoured when {@code allowMediaToken} is true, which the
     * HTTP filter sets for GET requests on media paths only.
     */
    public AuthResult authenticate(
            String authorizationHeader, String reviewToken, String mediaToken, boolean allowMediaToken) {
        if (authorizationHeader != null && authorizationHeader.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return fromJwt(authorizationHeader.substring(7).trim());
        }
        if (reviewToken != null && !reviewToken.isBlank()) {
            return fromReviewToken(reviewToken.trim());
        }
        if (allowMediaToken && mediaToken != null && !mediaToken.isBlank()) {
            return fromMediaToken(mediaToken.trim());
        }
        return new AuthResult(null, null);
    }

    private AuthResult fromJwt(String token) {
        Claims claims;
        try {
            claims = jwtService.parse(token);
        } catch (JwtException | IllegalArgumentException e) {
            return new AuthResult(null, "Your session has expired. Please log in again.");
        }
        if ("media".equals(claims.get("kind", String.class))) {
            return new AuthResult(null, "This token cannot be used here.");
        }
        if (revokedTokens.existsById(claims.getId())) {
            return new AuthResult(null, "You have been logged out. Please log in again.");
        }
        Optional<User> user = users.findById(Long.valueOf(claims.getSubject()));
        if (user.isEmpty()) {
            return new AuthResult(null, "Your session has expired. Please log in again.");
        }
        if (!user.get().isEnabled()) {
            return new AuthResult(null, "This account has been disabled.");
        }
        User u = user.get();
        FramoraPrincipal principal = new FramoraPrincipal(
                ActorType.EDITOR,
                u.getRole(),
                u.getId(),
                u.getName(),
                null,
                claims.getId(),
                claims.getExpiration().toInstant());
        return new AuthResult(authentication(principal, "ROLE_" + u.getRole().name()), null);
    }

    /** Editor identity limited to GET media calls. The project id inside the token is checked as well. */
    private AuthResult fromMediaToken(String token) {
        Claims claims;
        try {
            claims = jwtService.parse(token);
        } catch (JwtException | IllegalArgumentException e) {
            return new AuthResult(null, "This media link has expired. Please reload the page.");
        }
        if (!"media".equals(claims.get("kind", String.class))) {
            return new AuthResult(null, "This token cannot be used here.");
        }
        Optional<User> user = users.findById(Long.valueOf(claims.getSubject()));
        if (user.isEmpty() || !user.get().isEnabled()) {
            return new AuthResult(null, "Your session has expired. Please log in again.");
        }
        User u = user.get();
        FramoraPrincipal principal = new FramoraPrincipal(
                ActorType.EDITOR, u.getRole(), u.getId(), u.getName(), claims.get("pid", Long.class), null, null);
        return new AuthResult(authentication(principal, "ROLE_" + u.getRole().name()), null);
    }

    private AuthResult fromReviewToken(String token) {
        ReviewLinkService.Resolution resolution = reviewLinks.resolve(token);
        switch (resolution.status()) {
            case VALID:
                FramoraPrincipal principal = new FramoraPrincipal(
                        ActorType.CLIENT, null, null, resolution.clientName(), resolution.projectId(), null, null);
                return new AuthResult(authentication(principal, "ROLE_CLIENT"), null);
            case REVOKED:
                return new AuthResult(null, "This review link has been disabled by the editor.");
            case EXPIRED:
                return new AuthResult(null, "This review link has expired. Please ask the editor for a new one.");
            default:
                return new AuthResult(null, "This review link is not valid.");
        }
    }

    private Authentication authentication(FramoraPrincipal principal, String authority) {
        return new UsernamePasswordAuthenticationToken(
                principal, null, List.of(new SimpleGrantedAuthority(authority)));
    }

    /** {@code authentication} is null when nobody (or nobody valid) was found; {@code error} explains why. */
    public record AuthResult(Authentication authentication, String error) {}
}
