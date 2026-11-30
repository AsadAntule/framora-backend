package com.framora.security;

import com.framora.config.AppProperties;
import com.framora.domain.User;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.UUID;
import javax.crypto.SecretKey;
import org.springframework.stereotype.Service;

/**
 * Issues and checks the token-based sessions of editors (SRS 5.3). Tokens are short lived;
 * the client keeps the session alive with {@code POST /api/auth/refresh} while the editor is active,
 * so an inactive session expires on its own.
 */
@Service
public class JwtService {

    private static final long MEDIA_TOKEN_HOURS = 6;

    private final SecretKey key;
    private final long expiryMinutes;

    public JwtService(AppProperties props) {
        byte[] secret = props.jwt().secret().getBytes(StandardCharsets.UTF_8);
        if (secret.length < 32) {
            throw new IllegalStateException("framora.jwt.secret must be at least 32 characters long");
        }
        this.key = Keys.hmacShaKeyFor(secret);
        this.expiryMinutes = props.jwt().expiryMinutes();
    }

    public IssuedToken issue(User user) {
        Instant now = Instant.now();
        Instant expiresAt = now.plus(expiryMinutes, ChronoUnit.MINUTES);
        String jti = UUID.randomUUID().toString();
        String token = Jwts.builder()
                .id(jti)
                .subject(String.valueOf(user.getId()))
                .claim("role", user.getRole().name())
                .claim("name", user.getName())
                .issuedAt(Date.from(now))
                .expiration(Date.from(expiresAt))
                .signWith(key)
                .compact();
        return new IssuedToken(token, jti, expiresAt);
    }

    /**
     * A longer-lived token that can only be used to GET media (preview, thumbnail, attachments) of one
     * project. A {@code <video>} or {@code <img>} tag cannot send an Authorization header, and a
     * normal session token inside a URL would expire during playback.
     */
    public IssuedToken issueMedia(User user, Long projectId) {
        Instant now = Instant.now();
        Instant expiresAt = now.plus(MEDIA_TOKEN_HOURS, ChronoUnit.HOURS);
        String jti = UUID.randomUUID().toString();
        String token = Jwts.builder()
                .id(jti)
                .subject(String.valueOf(user.getId()))
                .claim("kind", "media")
                .claim("pid", projectId)
                .issuedAt(Date.from(now))
                .expiration(Date.from(expiresAt))
                .signWith(key)
                .compact();
        return new IssuedToken(token, jti, expiresAt);
    }

    /** Validates signature and expiry. Throws a {@link JwtException} for anything wrong. */
    public Claims parse(String token) {
        return Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload();
    }

    public record IssuedToken(String token, String jti, Instant expiresAt) {}
}
