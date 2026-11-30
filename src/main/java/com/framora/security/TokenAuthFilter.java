package com.framora.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.regex.Pattern;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Authenticates API calls. Editors send {@code Authorization: Bearer <jwt>}, clients send
 * {@code X-Review-Token: <token>}. Because a {@code <video>}, {@code <img>} or download link cannot set
 * headers, GET requests may pass the review token as {@code ?reviewToken=}, and GET requests on media
 * paths may pass an editor media token as {@code ?mediaToken=}.
 *
 * <p>Not a Spring bean on purpose: it is added to the security filter chain only, so it never runs twice.
 */
public class TokenAuthFilter extends OncePerRequestFilter {

    public static final String ERROR_ATTRIBUTE = "framora.authError";
    public static final String REVIEW_TOKEN_HEADER = "X-Review-Token";

    /** Paths that serve files. Only these accept a media token. */
    private static final Pattern MEDIA_PATH = Pattern.compile(
            "^/api/projects/\\d+/(versions/\\d+/(preview|thumbnail|original)|messages/\\d+/attachment|comments/\\d+/audio)$");

    private final TokenAuthenticator authenticator;

    public TokenAuthFilter(TokenAuthenticator authenticator) {
        this.authenticator = authenticator;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        boolean isGet = "GET".equals(request.getMethod());
        String reviewToken = request.getHeader(REVIEW_TOKEN_HEADER);
        if ((reviewToken == null || reviewToken.isBlank()) && isGet) {
            reviewToken = request.getParameter("reviewToken");
        }
        boolean mediaRequest = isGet && MEDIA_PATH.matcher(request.getRequestURI()).matches();
        String mediaToken = mediaRequest ? request.getParameter("mediaToken") : null;

        TokenAuthenticator.AuthResult result =
                authenticator.authenticate(request.getHeader("Authorization"), reviewToken, mediaToken, mediaRequest);
        if (result.authentication() != null) {
            SecurityContextHolder.getContext().setAuthentication(result.authentication());
        } else if (result.error() != null) {
            request.setAttribute(ERROR_ATTRIBUTE, result.error());
        }
        chain.doFilter(request, response);
    }
}
