package com.framora.config;

import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Refuses to start with development settings that would be a security hole: the default JWT secret, the
 * mock payment gateway (anybody could mark a payment as paid) or a preview that is a copy of the original
 * (the client could watch and take the full file before paying).
 *
 * <p>These settings are allowed only when {@code framora.dev-mode=true} (environment variable
 * {@code FRAMORA_DEV_MODE=true}, set automatically by the {@code h2} profile).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class StartupChecks {

    private static final String DEFAULT_SECRET_PREFIX = "dev-only-secret";

    private final AppProperties props;

    @PostConstruct
    void check() {
        boolean mockGateway = "mock".equalsIgnoreCase(props.payment().provider());
        boolean defaultSecret = props.jwt().secret().startsWith(DEFAULT_SECRET_PREFIX);
        boolean noFfmpeg = !props.ffmpeg().enabled();
        boolean mockSecrets = props.payment().webhookSecret().startsWith("mock")
                || props.payment().keySecret().startsWith("mock");

        if (props.devMode()) {
            log.warn("DEV MODE is on: mock payments, default secrets and API docs are allowed. Never use this on a public server.");
            return;
        }
        if (defaultSecret) {
            throw new IllegalStateException(
                    "framora.jwt.secret still has the development default. Set FRAMORA_JWT_SECRET (or FRAMORA_DEV_MODE=true for local use).");
        }
        if (mockGateway) {
            throw new IllegalStateException(
                    "framora.payment.provider is 'mock'. Use 'razorpay' (or FRAMORA_DEV_MODE=true for local use).");
        }
        if (mockSecrets) {
            throw new IllegalStateException("Payment gateway secrets are not configured.");
        }
        if (noFfmpeg) {
            throw new IllegalStateException(
                    "framora.ffmpeg.enabled=false would expose the full original as the preview. Enable FFmpeg (or FRAMORA_DEV_MODE=true for local use).");
        }
    }
}
