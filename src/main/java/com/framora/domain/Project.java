package com.framora.domain;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "projects")
@Getter
@Setter
@NoArgsConstructor
public class Project {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "editor_id", nullable = false)
    private User editor;

    @Column(nullable = false, length = 200)
    private String title;

    @Column(name = "client_name", nullable = false, length = 100)
    private String clientName;

    private LocalDate deadline;

    @Column(name = "included_revisions", nullable = false)
    private int includedRevisions = 2;

    /** Agreed price. Null or zero means the download is not payment protected. */
    @Column(name = "agreed_amount", precision = 12, scale = 2)
    private BigDecimal agreedAmount;

    @Column(nullable = false, length = 3)
    private String currency = "INR";

    /** Optional UPI ID / bank details for direct zero-fee transfer. */
    @Column(name = "payment_instructions", length = 500)
    private String paymentInstructions;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ProjectStatus status = ProjectStatus.DRAFT;

    /** Long random token of the secure review link (FR-6). Null until the editor shares the project. */
    @Column(name = "review_token", unique = true, length = 64)
    private String reviewToken;

    @Column(name = "review_expires_at")
    private Instant reviewExpiresAt;

    @Column(name = "review_revoked", nullable = false)
    private boolean reviewRevoked;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    /**
     * Projects are soft deleted: files, comments and chats are removed, but approval and payment
     * records stay as permanent history (SRS 3.9, 5.3).
     */
    @Column(name = "deleted_at")
    private Instant deletedAt;
}
