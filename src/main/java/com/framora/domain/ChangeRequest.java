package com.framora.domain;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** FR-14, FR-15, FR-18: a comment that the client marked as a required change. */
@Entity
@Table(name = "change_requests")
@Getter
@Setter
@NoArgsConstructor
public class ChangeRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "project_id", nullable = false)
    private Project project;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "comment_id", nullable = false, unique = true)
    private Comment comment;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 40)
    private ChangeStatus status = ChangeStatus.OPEN;

    /** Set when the client reopened a resolved request: links the new item to the original (FR-18). */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reopened_from_id")
    private ChangeRequest reopenedFrom;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "resolved_at")
    private Instant resolvedAt;
}
