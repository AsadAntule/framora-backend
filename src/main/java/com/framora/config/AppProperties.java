package com.framora.config;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** All Framora specific settings. See application.yml for the matching environment variables. */
@ConfigurationProperties(prefix = "framora")
public record AppProperties(
        @DefaultValue("http://localhost:4200") String frontendUrl,
        @DefaultValue("false") boolean requireHttps,
        @DefaultValue("false") boolean devMode,
        @DefaultValue Jwt jwt,
        @DefaultValue Cors cors,
        @DefaultValue Storage storage,
        @DefaultValue Ffmpeg ffmpeg,
        @DefaultValue Payment payment,
        @DefaultValue Revisions revisions,
        @DefaultValue Limits limits,
        @DefaultValue Admin admin) {

    public record Jwt(
            @DefaultValue("dev-only-secret-change-me-before-production-0123456789") String secret,
            @DefaultValue("30") long expiryMinutes) {}

    public record Cors(@DefaultValue("http://localhost:4200") List<String> allowedOrigins) {}

    public record Storage(
            @DefaultValue("local") String type,
            @DefaultValue("./data/storage") String localPath,
            String bucket,
            String region,
            String endpoint,
            String accessKey,
            String secretKey,
            @DefaultValue("3600") long presignSeconds) {}

    public record Ffmpeg(
            @DefaultValue("true") boolean enabled,
            @DefaultValue("ffmpeg") String path,
            @DefaultValue("720") int previewHeight,
            @DefaultValue("60") long timeoutMinutes) {}

    public record Payment(
            @DefaultValue("mock") String provider,
            @DefaultValue("mock-key-id") String keyId,
            @DefaultValue("mock-key-secret") String keySecret,
            @DefaultValue("mock-webhook-secret") String webhookSecret,
            @DefaultValue("INR") String defaultCurrency) {}

    public record Revisions(@DefaultValue("false") boolean enforceLimit) {}

    /** Size limits from SRS section 5.1. */
    public record Limits(
            @DefaultValue("2147483648") long maxVideoBytes,
            @DefaultValue("26214400") long maxAttachmentBytes,
            @DefaultValue("5") int maxLoginFailures) {}

    public record Admin(@DefaultValue("Administrator") String name, String email, String password) {}
}
