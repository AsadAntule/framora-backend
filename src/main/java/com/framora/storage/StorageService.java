package com.framora.storage;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Optional;
import org.springframework.core.io.Resource;

/**
 * Where video files and attachments live (SRS 4.3). Implementations: local disk for development
 * and S3-compatible object storage for production. Keys always look like {@code projects/{id}/...}.
 */
public interface StorageService {

    /** Stores a new object. Existing objects are never overwritten (SRS 5.2). */
    void put(String key, InputStream data, long length, String contentType) throws IOException;

    /** Stores a local file as a new object. Existing objects are never overwritten. */
    void putFile(String key, Path file, String contentType) throws IOException;

    /** The object as a Spring resource (supports HTTP range requests), if this backend serves files itself. */
    Optional<Resource> asResource(String key);

    /**
     * A short-lived direct URL, if this backend can hand the download to the storage service
     * (S3). When a filename is given the URL forces a download with that name.
     */
    Optional<URI> presignedGetUrl(String key, Duration validFor, String downloadFilename);

    void delete(String key);

    /** Deletes every object whose key starts with the prefix. */
    void deletePrefix(String prefix);
}
