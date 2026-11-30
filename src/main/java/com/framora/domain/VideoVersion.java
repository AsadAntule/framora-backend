package com.framora.domain;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(
        name = "video_versions",
        uniqueConstraints = @UniqueConstraint(columnNames = {"project_id", "version_number"}))
@Getter
@Setter
@NoArgsConstructor
public class VideoVersion {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "project_id", nullable = false)
    private Project project;

    @Column(name = "version_number", nullable = false)
    private int versionNumber;

    @Column(name = "original_filename", nullable = false, length = 255)
    private String originalFilename;

    @Column(name = "content_type", nullable = false, length = 100)
    private String contentType;

    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;

    /** Storage key of the untouched original file (FR-5). Null after the project was deleted. */
    @Column(name = "original_key", length = 500)
    private String originalKey;

    @Column(name = "preview_key", length = 500)
    private String previewKey;

    @Column(name = "preview_content_type", length = 100)
    private String previewContentType;

    @Column(name = "thumbnail_key", length = 500)
    private String thumbnailKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private VideoStatus status = VideoStatus.PROCESSING;

    @Column(name = "failure_reason", length = 500)
    private String failureReason;

    /** True once this version was approved (FR-20). Locked versions are never changed or removed. */
    @Column(nullable = false)
    private boolean locked;

    /** True after the project was deleted and its files were removed. */
    @Column(nullable = false)
    private boolean purged;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();
}
