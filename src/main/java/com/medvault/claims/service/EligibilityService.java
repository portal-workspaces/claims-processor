package com.medvault.claims.service;

import com.medvault.claims.model.EligibilityResponse;
import com.medvault.claims.repository.EligibilityResponseRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;
import java.util.Set;

/**
 * Handles insurance eligibility verification (EDI 270/271 workflow).
 *
 * In production, this would call out to a payer clearinghouse (e.g. Change Healthcare,
 * Availity, or Waystar) via X12 270 transaction. Here we simulate the response
 * to demonstrate the domain logic around benefit parsing.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class EligibilityService {

    private final EligibilityResponseRepository eligibilityRepo;

    /** Procedure codes that typically require prior authorization. */
    private static final Set<String> PRIOR_AUTH_CODES = Set.of(
            "27447", // Total knee arthroplasty
            "27130", // Total hip arthroplasty
            "70553", // MRI brain with/without contrast
            "72148"  // MRI lumbar spine without contrast
    );

    /**
     * Verifies insurance eligibility for a patient/payer combination and
     * optionally checks whether a specific procedure requires prior auth.
     *
     * @param patientId     the patient's internal identifier
     * @param payerId       the insurance payer identifier
     * @param procedureCode optional CPT code to check auth requirements
     * @return eligibility response with coverage and benefit details
     */
    public EligibilityResponse verifyEligibility(String patientId, String payerId, String procedureCode) {
        log.info("Verifying eligibility for patient={} payer={} procedure={}",
                patientId, payerId, procedureCode);

        // Check if we already have a recent verification (within 24h in production)
        Optional<EligibilityResponse> cached = eligibilityRepo
                .findFirstByPatientIdAndPayerIdOrderByVerifiedAtDesc(patientId, payerId);

        if (cached.isPresent() && isStillFresh(cached.get())) {
            EligibilityResponse existing = cached.get();
            // Re-check prior auth for new procedure even on cached response
            if (procedureCode != null) {
                existing.setPriorAuthRequired(requiresPriorAuth(procedureCode));
            }
            log.info("Returning cached eligibility response id={}", existing.getId());
            return existing;
        }

        // Simulate clearinghouse call - in production this hits a real 270/271 endpoint
        EligibilityResponse response = performEligibilityInquiry(patientId, payerId, procedureCode);
        EligibilityResponse saved = eligibilityRepo.save(response);
        log.info("Stored new eligibility response id={} status={}", saved.getId(), saved.getCoverageStatus());
        return saved;
    }

    /**
     * Looks up the latest eligibility info for a patient/payer pair.
     * Returns empty if no verification has been performed.
     */
    public Optional<EligibilityResponse> getLatestEligibility(String patientId, String payerId) {
        return eligibilityRepo.findFirstByPatientIdAndPayerIdOrderByVerifiedAtDesc(patientId, payerId);
    }

    /**
     * Determines whether a procedure code is on the prior-authorization list.
     */
    public boolean requiresPriorAuth(String procedureCode) {
        return procedureCode != null && PRIOR_AUTH_CODES.contains(procedureCode.trim());
    }

    // ---- Internal ----

    private boolean isStillFresh(EligibilityResponse response) {
        // Consider responses older than the current calendar day as stale
        return response.getVerifiedAt() != null
                && response.getVerifiedAt().toLocalDate().equals(LocalDate.now());
    }

    /**
     * Simulates an EDI 270 eligibility inquiry and builds a 271 response.
     * A real implementation would serialize X12 270, POST to the clearinghouse,
     * parse the 271 response, and map it to our domain model.
     */
    private EligibilityResponse performEligibilityInquiry(String patientId, String payerId, String procedureCode) {
        return EligibilityResponse.builder()
                .patientId(patientId)
                .payerId(payerId)
                .subscriberId("SUB-" + patientId)
                .coverageStatus(EligibilityResponse.CoverageStatus.ACTIVE)
                .planName("MedVault PPO Gold")
                .planGroupNumber("GRP-" + payerId + "-001")
                .coverageStartDate(LocalDate.now().minusMonths(6))
                .coverageEndDate(null) // ongoing
                .individualDeductible(new BigDecimal("1500.00"))
                .individualDeductibleMet(new BigDecimal("750.00"))
                .familyDeductible(new BigDecimal("3000.00"))
                .familyDeductibleMet(new BigDecimal("1200.00"))
                .copayAmount(new BigDecimal("30.00"))
                .coinsuranceRate(new BigDecimal("0.2000"))
                .outOfPocketMax(new BigDecimal("6000.00"))
                .outOfPocketMet(new BigDecimal("1800.00"))
                .priorAuthRequired(procedureCode != null && requiresPriorAuth(procedureCode))
                .notes("Simulated eligibility response for development")
                .build();
    }
}
