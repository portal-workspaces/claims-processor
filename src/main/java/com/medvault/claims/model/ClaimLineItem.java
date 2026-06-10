package com.medvault.claims.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDate;

@Entity
@Table(name = "claim_line_items")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ClaimLineItem {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private String id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "claim_id", nullable = false)
    @JsonIgnore
    private Claim claim;

    /** CPT procedure code (e.g. 99213 for office visit, level 3). */
    @Column(nullable = false, length = 10)
    private String procedureCode;

    /** CPT modifier (e.g. 25 for significant, separately identifiable E/M). */
    @Column(length = 4)
    private String modifier;

    @Column(nullable = false)
    @Builder.Default
    private int quantity = 1;

    @Column(precision = 10, scale = 2, nullable = false)
    private BigDecimal chargedAmount;

    @Column(precision = 10, scale = 2)
    @Builder.Default
    private BigDecimal allowedAmount = BigDecimal.ZERO;

    @Column(precision = 10, scale = 2)
    @Builder.Default
    private BigDecimal paidAmount = BigDecimal.ZERO;

    @Column(nullable = false)
    private LocalDate serviceDate;

    /**
     * CMS Place of Service code.
     * 11 = Office, 21 = Inpatient Hospital, 22 = Outpatient Hospital,
     * 23 = Emergency Room, 31 = Skilled Nursing Facility, etc.
     */
    @Column(length = 2)
    @Builder.Default
    private String placeOfService = "11";

    /** NPI of the rendering provider for this specific service line. */
    private String renderingProvider;
}
