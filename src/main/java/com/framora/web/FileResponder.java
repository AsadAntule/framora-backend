package com.framora.web;

import com.framora.config.AppProperties;
import com.framora.service.FileTarget;
import com.framora.storage.StorageService;
import com.framora.web.error.ApiException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;

/**
 * Sends a stored file to the browser. With S3 the browser is redirected to a short-lived pre-signed URL,
 * so large videos never pass through this server. With local storage the file is streamed, and Spring
 * answers HTTP range requests, which makes seeking in the video player work.
 */
@Component
@RequiredArgsConstructor
public class FileResponder {

    private final StorageService storage;
    private final AppProperties props;

    public ResponseEntity<?> serve(FileTarget target, boolean asAttachment) {
        Optional<URI> presigned = storage.presignedGetUrl(
                target.key(),
                Duration.ofSeconds(props.storage().presignSeconds()),
                asAttachment ? target.filename() : null);
        if (presigned.isPresent()) {
            return ResponseEntity.status(HttpStatus.FOUND)
                    .location(presigned.get())
                    .header(HttpHeaders.CACHE_CONTROL, "no-store")
                    .build();
        }

        Resource resource = storage.asResource(target.key())
                .orElseThrow(() -> ApiException.notFound("The file could not be found."));
        ContentDisposition disposition = (asAttachment ? ContentDisposition.attachment() : ContentDisposition.inline())
                .filename(target.filename(), StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(target.contentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .header(HttpHeaders.CACHE_CONTROL, asAttachment ? "no-store" : "private, max-age=3600")
                .body(resource);
    }
}
