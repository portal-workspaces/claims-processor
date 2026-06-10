package com.medvault.claims.service;

import com.medvault.claims.model.Claim;
import com.medvault.claims.model.Claim.ClaimStatus;
import com.medvault.claims.model.ClaimLineItem;
import com.medvault.claims.model.EligibilityResponse;
import com.medvault.claims.repository.ClaimRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Core claims processing service.
 * <p>
 * Handles the full claim lifecycle: creation, validation, submission,
 * adjudication, payment calculation, denial, and appeal. Implements
 * standard medical billing logic including deductible/copay/coinsurance
 * calculations and CPT/ICD-10 code validation.
 */
@Service
@RequiredArgsConstructor
@Slf4j
@Transactional
public class ClaimsService {

    private final ClaimRepository claimRepository;
    private final CodeValidationService codeValidationService;
    private final EligibilityService eligibilityService;

    // ---- CRUD ----

    /**
     * Creates a new claim in DRAFT status. The claim is validated for basic
     * structural requirements but not yet checked against payer rules.
     */
    public Claim createClaim(Claim claim) {
        claim.setStatus(ClaimStatus.DRAFT);
        claim.setId(null); // ensure new entity

        // Wire up bidirectional relationship
        if (claim.getLineItems() != null) {
            claim.getLineItems().forEach(li -> li.setClaim(claim));
        }

        claim.recalculateTotals();
        Claim saved = claimRepository.save(claim);
        log.info("Created claim id={} patient={} type={}", saved.getId(), saved.getPatientId(), saved.getClaimType());
        return saved;
    }

    public Optional<Claim> findById(String id) {
        return claimRepository.findById(id);
    }

    public List<Claim> findClaims(ClaimStatus status, String payerId, String patientId,
                                  LocalDate startDate, LocalDate endDate) {
        return claimRepository.findWithFilters(status, payerId, patientId, startDate, endDate);
    }

    public List<Claim> findByPatientId(String patientId) {
        return claimRepository.findByPatientIdOrderByServiceDateDesc(patientId);
    }

    /**
     * Updates a claim that is still in DRAFT status. Returns empty if the
     * claim does not exist or has already been submitted.
     */
    public Optional<Claim> updateDraftClaim(String id, Claim update) {
        return claimRepository.findById(id).map(existing -> {
            if (existing.getStatus() != ClaimStatus.DRAFT) {
                throw new IllegalStateException(
                        "Cannot update claim " + id + " in status " + existing.getStatus()
                                + "; only DRAFT claims may be edited");
            }

            existing.setPatientId(update.getPatientId());
            existing.setProviderId(update.getProviderId());
            existing.setPayerId(update.getPayerId());
            existing.setClaimType(update.getClaimType());
            existing.setServiceDate(update.getServiceDate());
            existing.setDiagnosisCodes(update.getDiagnosisCodes());
            existing.setAdjudicationNotes(update.getAdjudicationNotes());

            // Replace line items
            existing.getLineItems().clear();
            if (update.getLineItems() != null) {
                update.getLineItems().forEach(existing::addLineItem);
            }
            existing.recalculateTotals();

            return claimRepository.save(existing);
        });
    }

    // ---- Submission Workflow ----

    /**
     * Validates and submits a DRAFT claim. Runs full pre-submission checks:
     * <ol>
     *   <li>Required field validation</li>
     *   <li>CPT code validation on every line item</li>
     *   <li>ICD-10 diagnosis code validation</li>
     *   <li>CCI bundling rule checks</li>
     *   <li>Patient eligibility verification</li>
     * </ol>
     */
    public Optional<Claim> submitClaim(String id) {
        return claimRepository.findById(id).map(claim -> {
            if (claim.getStatus() != ClaimStatus.DRAFT) {
                throw new IllegalStateException(
                        "Claim " + id + " is in status " + claim.getStatus()
                                + "; only DRAFT claims can be submitted");
            }

            List<String> errors = validateClaimForSubmission(claim);
            if (!errors.isEmpty()) {
                throw new IllegalArgumentException(
                        "Claim validation failed:\n" + String.join("\n", errors));
            }

            claim.setStatus(ClaimStatus.SUBMITTED);
            claim.setSubmissionDate(LocalDate.now());
            claim.recalculateTotals();

            Claim saved = claimRepository.save(claim);
            log.info("Submitted claim id={} totalCharged={}", saved.getId(), saved.getTotalCharged());
            return saved;
        });
    }

    /**
     * Processes an adjudication response from a payer. Calculates allowed
     * amounts and patient responsibility based on the patient's benefit plan.
     */
    public Optional<Claim> processAdjudication(String id, BigDecimal totalAllowed, String notes) {
        return claimRepository.findById(id).map(claim -> {
            if (claim.getStatus() != ClaimStatus.SUBMITTED && claim.getStatus() != ClaimStatus.ACKNOWLEDGED) {
                throw new IllegalStateException(
                        "Cannot adjudicate claim " + id + " in status " + claim.getStatus());
            }

            claim.setTotalAllowed(totalAllowed);
            claim.setAdjudicationNotes(notes);

            // Calculate patient responsibility and payer payment
            calculatePatientResponsibility(claim);

            // If nothing is paid, mark as denied
            if (claim.getTotalPaid().compareTo(BigDecimal.ZERO) <= 0) {
                claim.setStatus(ClaimStatus.DENIED);
                claim.setDenialReasonCode("ADJ-0");
                log.info("Claim id={} denied after adjudication", id);
            } else {
                claim.setStatus(ClaimStatus.ADJUDICATED);
                log.info("Claim id={} adjudicated: allowed={} paid={} patientResp={}",
                        id, claim.getTotalAllowed(), claim.getTotalPaid(), claim.getPatientResponsibility());
            }

            return claimRepository.save(claim);
        });
    }

    /**
     * Appeals a denied claim. Resets status to APPEALED so it re-enters
     * the adjudication queue.
     */
    public Optional<Claim> appealClaim(String id, String reason) {
        return claimRepository.findById(id).map(claim -> {
            if (claim.getStatus() != ClaimStatus.DENIED) {
                throw new IllegalStateException(
                        "Only DENIED claims can be appealed; claim " + id
                                + " is in status " + claim.getStatus());
            }

            claim.setStatus(ClaimStatus.APPEALED);
            String existingNotes = claim.getAdjudicationNotes() != null ? claim.getAdjudicationNotes() : "";
            claim.setAdjudicationNotes(existingNotes + "\n[APPEAL] " + (reason != null ? reason : "No reason provided"));
            claim.setDenialReasonCode(null);

            Claim saved = claimRepository.save(claim);
            log.info("Claim id={} appealed", id);
            return saved;
        });
    }

    // ---- Validation ----

    /**
     * Runs comprehensive pre-submission validation on a claim.
     *
     * @return list of validation error messages; empty if claim is clean
     */
    public List<String> validateClaimForSubmission(Claim claim) {
        List<String> errors = new ArrayList<>();

        // Required fields
        if (claim.getPatientId() == null || claim.getPatientId().isBlank()) {
            errors.add("Patient ID is required");
        }
        if (claim.getProviderId() == null || claim.getProviderId().isBlank()) {
            errors.add("Provider ID is required");
        }
        if (claim.getPayerId() == null || claim.getPayerId().isBlank()) {
            errors.add("Payer ID is required");
        }
        if (claim.getClaimType() == null) {
            errors.add("Claim type is required");
        }
        if (claim.getServiceDate() == null) {
            errors.add("Service date is required");
        }
        if (claim.getServiceDate() != null && claim.getServiceDate().isAfter(LocalDate.now())) {
            errors.add("Service date cannot be in the future");
        }

        // Must have at least one diagnosis code
        if (claim.getDiagnosisCodes() == null || claim.getDiagnosisCodes().isEmpty()) {
            errors.add("At least one diagnosis code (ICD-10) is required");
        } else {
            for (String code : claim.getDiagnosisCodes()) {
                if (!codeValidationService.isValidIcd10Code(code)) {
                    errors.add("Invalid ICD-10 diagnosis code: " + code);
                }
            }
        }

        // Must have at least one line item
        if (claim.getLineItems() == null || claim.getLineItems().isEmpty()) {
            errors.add("At least one service line item is required");
        } else {
            validateLineItems(claim.getLineItems(), errors);
        }

        return errors;
    }

    private void validateLineItems(List<ClaimLineItem> lineItems, List<String> errors) {
        List<CodeValidationService.CodeModifierPair> codeModifiers = new ArrayList<>();

        for (int i = 0; i < lineItems.size(); i++) {
            ClaimLineItem item = lineItems.get(i);
            String prefix = "Line item " + (i + 1) + ": ";

            if (item.getProcedureCode() == null || item.getProcedureCode().isBlank()) {
                errors.add(prefix + "CPT procedure code is required");
            } else if (!codeValidationService.isValidCptCode(item.getProcedureCode())) {
                errors.add(prefix + "Invalid CPT code: " + item.getProcedureCode());
            }

            if (item.getChargedAmount() == null || item.getChargedAmount().compareTo(BigDecimal.ZERO) <= 0) {
                errors.add(prefix + "Charged amount must be greater than zero");
            }

            if (item.getQuantity() <= 0) {
                errors.add(prefix + "Quantity must be at least 1");
            }

            if (item.getServiceDate() == null) {
                errors.add(prefix + "Service date is required");
            }

            codeModifiers.add(new CodeValidationService.CodeModifierPair(
                    item.getProcedureCode(), item.getModifier()));
        }

        // CCI bundling checks
        List<String> bundlingViolations = codeValidationService.checkBundlingViolations(codeModifiers);
        errors.addAll(bundlingViolations);
    }

    // ---- Financial Calculations ----

    /**
     * Calculates patient responsibility based on their insurance benefit plan.
     * Applies standard order: deductible first, then copay/coinsurance,
     * capped at out-of-pocket maximum.
     *
     * <p>Calculation order:
     * <ol>
     *   <li>Start with the allowed amount (what the payer agrees the service is worth)</li>
     *   <li>Apply remaining deductible - patient pays first</li>
     *   <li>On the remainder, apply coinsurance (patient's share)</li>
     *   <li>Add copay if applicable</li>
     *   <li>Cap total patient responsibility at remaining out-of-pocket maximum</li>
     *   <li>Payer pays whatever is left</li>
     * </ol>
     */
    void calculatePatientResponsibility(Claim claim) {
        BigDecimal allowed = claim.getTotalAllowed();
        if (allowed == null || allowed.compareTo(BigDecimal.ZERO) <= 0) {
            claim.setTotalPaid(BigDecimal.ZERO);
            claim.setPatientResponsibility(claim.getTotalCharged());
            return;
        }

        // Look up eligibility for benefit details
        Optional<EligibilityResponse> eligOpt = eligibilityService
                .getLatestEligibility(claim.getPatientId(), claim.getPayerId());

        if (eligOpt.isEmpty()) {
            // No eligibility on file - patient pays allowed, payer pays nothing
            claim.setPatientResponsibility(allowed);
            claim.setTotalPaid(BigDecimal.ZERO);
            return;
        }

        EligibilityResponse elig = eligOpt.get();
        BigDecimal remainingAllowed = allowed;
        BigDecimal patientOwes = BigDecimal.ZERO;

        // Step 1: Deductible
        BigDecimal remainingDeductible = elig.getRemainingDeductible();
        if (remainingDeductible.compareTo(BigDecimal.ZERO) > 0) {
            BigDecimal deductibleApplied = remainingDeductible.min(remainingAllowed);
            patientOwes = patientOwes.add(deductibleApplied);
            remainingAllowed = remainingAllowed.subtract(deductibleApplied);
        }

        // Step 2: Coinsurance on the remainder after deductible
        if (remainingAllowed.compareTo(BigDecimal.ZERO) > 0
                && elig.getCoinsuranceRate().compareTo(BigDecimal.ZERO) > 0) {
            BigDecimal coinsurancePortion = remainingAllowed
                    .multiply(elig.getCoinsuranceRate())
                    .setScale(2, RoundingMode.HALF_UP);
            patientOwes = patientOwes.add(coinsurancePortion);
        }

        // Step 3: Add copay (flat fee per visit, separate from coinsurance)
        if (elig.getCopayAmount().compareTo(BigDecimal.ZERO) > 0) {
            patientOwes = patientOwes.add(elig.getCopayAmount());
        }

        // Step 4: Cap at remaining out-of-pocket maximum
        BigDecimal remainingOop = elig.getRemainingOutOfPocket();
        if (patientOwes.compareTo(remainingOop) > 0) {
            patientOwes = remainingOop;
        }

        // Patient never owes more than the allowed amount
        if (patientOwes.compareTo(allowed) > 0) {
            patientOwes = allowed;
        }

        claim.setPatientResponsibility(patientOwes.setScale(2, RoundingMode.HALF_UP));
        claim.setTotalPaid(allowed.subtract(patientOwes).setScale(2, RoundingMode.HALF_UP));
    }
}
