package com.medvault.claims.model;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "claims", indexes = {
        @Index(name = "idx_claim_patient", columnList = "patientId"),
        @Index(name = "idx_claim_payer", columnList = "payerId"),
        @Index(name = "idx_claim_status", columnList = "status"),
        @Index(name = "idx_claim_submission_date", columnList = "submissionDate")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Claim {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private String id;

    @Column(nullable = false)
    private String patientId;

    @Column(nullable = false)
    private String providerId;

    @Column(nullable = false)
    private String payerId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ClaimType claimType;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    @Builder.Default
    private ClaimStatus status = ClaimStatus.DRAFT;

    @Column(nullable = false)
    private LocalDate serviceDate;

    private LocalDate submissionDate;

    @Column(precision = 12, scale = 2)
    @Builder.Default
    private BigDecimal totalCharged = BigDecimal.ZERO;

    @Column(precision = 12, scale = 2)
    @Builder.Default
    private BigDecimal totalAllowed = BigDecimal.ZERO;

    @Column(precision = 12, scale = 2)
    @Builder.Default
    private BigDecimal totalPaid = BigDecimal.ZERO;

    @Column(precision = 12, scale = 2)
    @Builder.Default
    private BigDecimal patientResponsibility = BigDecimal.ZERO;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "claim_diagnosis_codes", joinColumns = @JoinColumn(name = "claim_id"))
    @Column(name = "diagnosis_code")
    @Builder.Default
    private List<String> diagnosisCodes = new ArrayList<>();

    @OneToMany(mappedBy = "claim", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    @Builder.Default
    private List<ClaimLineItem> lineItems = new ArrayList<>();

    @Column(length = 2000)
    private String adjudicationNotes;

    private String denialReasonCode;

    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
        updatedAt = LocalDateTime.now();
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }

    public void addLineItem(ClaimLineItem item) {
        lineItems.add(item);
        item.setClaim(this);
    }

    public void removeLineItem(ClaimLineItem item) {
        lineItems.remove(item);
        item.setClaim(null);
    }

    /**
     * Recalculates totalCharged from all line items.
     */
    public void recalculateTotals() {
        this.totalCharged = lineItems.stream()
                .map(li -> li.getChargedAmount().multiply(BigDecimal.valueOf(li.getQuantity())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public enum ClaimType {
        PROFESSIONAL,
        INSTITUTIONAL,
        DENTAL,
        PHARMACY
    }

    public enum ClaimStatus {
        DRAFT,
        SUBMITTED,
        ACKNOWLEDGED,
        ADJUDICATED,
        PAID,
        DENIED,
        APPEALED
    }
}
