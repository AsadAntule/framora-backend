package com.framora.security;

import java.security.Principal;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

/**
 * Applies the same access rules to WebSocket as to REST: the CONNECT frame must carry a valid editor token
 * ({@code Authorization: Bearer ...}) or a client review token ({@code X-Review-Token}), and a subscription
 * to {@code /topic/projects/{id}} is only allowed for the owner editor or the client of that project.
 */
@Component
@RequiredArgsConstructor
public class StompAuthInterceptor implements ChannelInterceptor {

    private static final Pattern PROJECT_TOPIC = Pattern.compile("^/topic/projects/(\\d+)(/editor)?$");

    private final TokenAuthenticator authenticator;
    private final AccessGuard guard;

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null || accessor.getCommand() == null) {
            return message;
        }
        switch (accessor.getCommand()) {
            case CONNECT -> {
                TokenAuthenticator.AuthResult result = authenticator.authenticate(
                        accessor.getFirstNativeHeader("Authorization"),
                        accessor.getFirstNativeHeader("X-Review-Token"),
                        null,
                        false);
                if (result.authentication() == null) {
                    throw new MessagingException(
                            result.error() != null ? result.error() : "Please log in to continue.");
                }
                accessor.setUser(result.authentication());
            }
            case SUBSCRIBE -> {
                FramoraPrincipal caller = principal(accessor);
                Matcher topic = PROJECT_TOPIC.matcher(accessor.getDestination() == null ? "" : accessor.getDestination());
                if (caller == null || !topic.matches() || !guard.canAccess(caller, Long.valueOf(topic.group(1)))
                        || (topic.group(2) != null && !caller.isEditor())) {
                    throw new MessagingException("You do not have access to this project.");
                }
            }
            case SEND -> throw new MessagingException(
                    "Sending messages over WebSocket is not supported. Please use the REST API.");
            default -> {
                // heartbeats, disconnects, acknowledgements: nothing to check
            }
        }
        return message;
    }

    private FramoraPrincipal principal(StompHeaderAccessor accessor) {
        Principal user = accessor.getUser();
        if (user instanceof Authentication authentication && authentication.getPrincipal() instanceof FramoraPrincipal p) {
            return p;
        }
        return null;
    }
}
