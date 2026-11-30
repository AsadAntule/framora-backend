package com.framora.domain;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** FR-25: editor-only note. No client facing endpoint ever reads this table. */
@Entity
@Table(name = "private_notes")
@Getter
@Setter
@NoArgsConstructor
public class PrivateNote {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "project_id", nullable = false)
    private Long projectId;

    @Column(name = "author_user_id", nullable = false)
    private Long authorUserId;

    @Column(name = "body", nullable = false, length = 4000)
    private String text;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();
}
