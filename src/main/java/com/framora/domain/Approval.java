package com.framora.domain;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.Immutable;

/**
 * FR-19, FR-20: permanent approval record. The entity is immutable, every column is
 * non-updatable, and {@code ApprovalRepository} offers no delete method, so a record can
 * never be edited or removed through the application.
 */
@Entity
@Immutable
@Table(
        name = "approvals",
        uniqueConstraints = @UniqueConstraint(columnNames = {"version_id"}))
@Getter
@Setter
@NoArgsConstructor
public class Approval {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "project_id", nullable = false, updatable = false)
    private Project project;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "version_id", nullable = false, updatable = false)
    private VideoVersion version;

    /** Copy of the version number, so the history stays readable even after a project is purged. */
    @Column(name = "version_number", nullable = false, updatable = false)
    private int versionNumber;

    @Column(name = "approver_name", nullable = false, updatable = false, length = 100)
    private String approverName;

    @Column(name = "approved_at", nullable = false, updatable = false)
    private Instant approvedAt = Instant.now();
}
