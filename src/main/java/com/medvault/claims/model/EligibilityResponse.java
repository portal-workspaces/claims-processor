package com.medvault.claims.model;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Stores the result of an insurance eligibility verification (EDI 271 response).
 * Captures plan details, benefit levels, and remaining accumulators so the
 * claims adjudication engine can calculate patient responsibility accurately.
 */
@Entity
@Table(name = "eligibility_responses", indexes = {
        @Index(name = "idx_elig_patient", columnList = "patientId"),
        @Index(name = "idx_elig_payer", columnList = "payerId")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class EligibilityResponse {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private String id;

    @Column(nullable = false)
    private String patientId;

    @Column(nullable = false)
    private String payerId;

    private String subscriberId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    @Builder.Default
    private CoverageStatus coverageStatus = CoverageStatus.UNKNOWN;

    private String planName;

    private String planGroupNumber;

    /** Effective date of coverage. */
    private LocalDate coverageStartDate;

    /** Termination date of coverage, null if still active. */
    private LocalDate coverageEndDate;

    // --- Benefit accumulators ---

    /** Annual individual deductible. */
    @Column(precision = 10, scale = 2)
    @Builder.Default
    private BigDecimal individualDeductible = BigDecimal.ZERO;

    /** Amount of individual deductible already met this plan year. */
    @Column(precision = 10, scale = 2)
    @Builder.Default
    private BigDecimal individualDeductibleMet = BigDecimal.ZERO;

    /** Family deductible. */
    @Column(precision = 10, scale = 2)
    @Builder.Default
    private BigDecimal familyDeductible = BigDecimal.ZERO;

    @Column(precision = 10, scale = 2)
    @Builder.Default
    private BigDecimal familyDeductibleMet = BigDecimal.ZERO;

    /** Copay amount for in-network office visits. */
    @Column(precision = 10, scale = 2)
    @Builder.Default
    private BigDecimal copayAmount = BigDecimal.ZERO;

    /** Coinsurance percentage (e.g. 0.20 for 80/20 plan). */
    @Column(precision = 5, scale = 4)
    @Builder.Default
    private BigDecimal coinsuranceRate = BigDecimal.ZERO;

    /** Individual out-of-pocket maximum. */
    @Column(precision = 10, scale = 2)
    @Builder.Default
    private BigDecimal outOfPocketMax = BigDecimal.ZERO;

    /** Amount applied toward out-of-pocket max this plan year. */
    @Column(precision = 10, scale = 2)
    @Builder.Default
    private BigDecimal outOfPocketMet = BigDecimal.ZERO;

    /** Whether prior authorization is required for the requested service. */
    @Builder.Default
    private boolean priorAuthRequired = false;

    private String priorAuthNumber;

    @Column(length = 1000)
    private String notes;

    @Column(nullable = false, updatable = false)
    private LocalDateTime verifiedAt;

    @PrePersist
    protected void onCreate() {
        verifiedAt = LocalDateTime.now();
    }

    /**
     * Returns the remaining individual deductible the patient must satisfy.
     */
    public BigDecimal getRemainingDeductible() {
        return individualDeductible.subtract(individualDeductibleMet).max(BigDecimal.ZERO);
    }

    /**
     * Returns the remaining amount before the patient hits out-of-pocket max.
     */
    public BigDecimal getRemainingOutOfPocket() {
        return outOfPocketMax.subtract(outOfPocketMet).max(BigDecimal.ZERO);
    }

    public boolean isActive() {
        LocalDate today = LocalDate.now();
        boolean started = coverageStartDate == null || !today.isBefore(coverageStartDate);
        boolean notEnded = coverageEndDate == null || !today.isAfter(coverageEndDate);
        return coverageStatus == CoverageStatus.ACTIVE && started && notEnded;
    }

    public enum CoverageStatus {
        ACTIVE,
        INACTIVE,
        UNKNOWN
    }
}
