package com.framora.domain;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * A timestamp comment (parent == null) or a reply inside its thread (FR-8, FR-9).
 * Every comment belongs to exactly one video version (FR-17).
 */
@Entity
@Table(name = "comments")
@Getter
@Setter
@NoArgsConstructor
public class Comment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "project_id", nullable = false)
    private Project project;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "version_id", nullable = false)
    private VideoVersion version;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "parent_id")
    private Comment parent;

    @Enumerated(EnumType.STRING)
    @Column(name = "author_type", nullable = false, length = 10)
    private ActorType authorType;

    @Column(name = "author_user_id")
    private Long authorUserId;

    @Column(name = "author_name", nullable = false, length = 100)
    private String authorName;

    @Column(name = "body", nullable = false, length = 4000)
    private String text;

    /** Position in the video in milliseconds. Set on top-level comments, null on replies. */
    @Column(name = "timestamp_ms")
    private Long timestampMs;

    /** FR-10: drawing as JSON (tool, colour, normalised points). */
    @Column(name = "drawing_data", columnDefinition = "TEXT")
    private String drawingData;

    /** Optional voice recording attached to this comment or reply. */
    @Column(name = "audio_key", length = 500)
    private String audioKey;

    @Column(name = "audio_name", length = 200)
    private String audioName;

    @Column(name = "audio_size")
    private Long audioSize;

    @Column(name = "audio_content_type", length = 120)
    private String audioContentType;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();
}
