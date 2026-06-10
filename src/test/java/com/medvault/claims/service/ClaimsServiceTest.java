package com.medvault.claims.service;

import com.medvault.claims.model.Claim;
import com.medvault.claims.model.Claim.ClaimStatus;
import com.medvault.claims.model.Claim.ClaimType;
import com.medvault.claims.model.ClaimLineItem;
import com.medvault.claims.model.EligibilityResponse;
import com.medvault.claims.repository.ClaimRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ClaimsServiceTest {

    @Mock
    private ClaimRepository claimRepository;

    @Spy
    private CodeValidationService codeValidationService = new CodeValidationService();

    @Mock
    private EligibilityService eligibilityService;

    @InjectMocks
    private ClaimsService claimsService;

    private Claim validClaim;

    @BeforeEach
    void setUp() {
        ClaimLineItem lineItem = ClaimLineItem.builder()
                .procedureCode("99213")
                .chargedAmount(new BigDecimal("150.00"))
                .quantity(1)
                .serviceDate(LocalDate.of(2024, 3, 15))
                .placeOfService("11")
                .build();

        validClaim = Claim.builder()
                .patientId("PAT-001")
                .providerId("NPI-1234567890")
                .payerId("PAYER-BCBS")
                .claimType(ClaimType.PROFESSIONAL)
                .serviceDate(LocalDate.of(2024, 3, 15))
                .diagnosisCodes(new ArrayList<>(List.of("J06.9", "R05.9")))
                .lineItems(new ArrayList<>(List.of(lineItem)))
                .build();
    }

    // ---- Validation Tests ----

    @Nested
    @DisplayName("Claim Validation")
    class ValidationTests {

        @Test
        @DisplayName("Valid claim passes all validation checks")
        void validClaimPassesValidation() {
            List<String> errors = claimsService.validateClaimForSubmission(validClaim);
            assertThat(errors).isEmpty();
        }

        @Test
        @DisplayName("Missing patient ID fails validation")
        void missingPatientIdFails() {
            validClaim.setPatientId(null);
            List<String> errors = claimsService.validateClaimForSubmission(validClaim);
            assertThat(errors).anyMatch(e -> e.contains("Patient ID"));
        }

        @Test
        @DisplayName("Missing provider ID fails validation")
        void missingProviderIdFails() {
            validClaim.setProviderId("");
            List<String> errors = claimsService.validateClaimForSubmission(validClaim);
            assertThat(errors).anyMatch(e -> e.contains("Provider ID"));
        }

        @Test
        @DisplayName("Missing payer ID fails validation")
        void missingPayerIdFails() {
            validClaim.setPayerId(null);
            List<String> errors = claimsService.validateClaimForSubmission(validClaim);
            assertThat(errors).anyMatch(e -> e.contains("Payer ID"));
        }

        @Test
        @DisplayName("Future service date fails validation")
        void futureServiceDateFails() {
            validClaim.setServiceDate(LocalDate.now().plusDays(30));
            List<String> errors = claimsService.validateClaimForSubmission(validClaim);
            assertThat(errors).anyMatch(e -> e.contains("future"));
        }

        @Test
        @DisplayName("Missing diagnosis codes fails validation")
        void missingDiagnosisCodesFails() {
            validClaim.setDiagnosisCodes(new ArrayList<>());
            List<String> errors = claimsService.validateClaimForSubmission(validClaim);
            assertThat(errors).anyMatch(e -> e.contains("diagnosis code"));
        }

        @Test
        @DisplayName("Invalid ICD-10 code fails validation")
        void invalidIcd10CodeFails() {
            validClaim.setDiagnosisCodes(new ArrayList<>(List.of("INVALID")));
            List<String> errors = claimsService.validateClaimForSubmission(validClaim);
            assertThat(errors).anyMatch(e -> e.contains("Invalid ICD-10"));
        }

        @Test
        @DisplayName("Invalid CPT code fails validation")
        void invalidCptCodeFails() {
            validClaim.getLineItems().get(0).setProcedureCode("00000");
            List<String> errors = claimsService.validateClaimForSubmission(validClaim);
            assertThat(errors).anyMatch(e -> e.contains("Invalid CPT"));
        }

        @Test
        @DisplayName("Zero charged amount fails validation")
        void zeroChargedAmountFails() {
            validClaim.getLineItems().get(0).setChargedAmount(BigDecimal.ZERO);
            List<String> errors = claimsService.validateClaimForSubmission(validClaim);
            assertThat(errors).anyMatch(e -> e.contains("Charged amount"));
        }

        @Test
        @DisplayName("No line items fails validation")
        void noLineItemsFails() {
            validClaim.setLineItems(new ArrayList<>());
            List<String> errors = claimsService.validateClaimForSubmission(validClaim);
            assertThat(errors).anyMatch(e -> e.contains("line item"));
        }

        @Test
        @DisplayName("Bundling violation detected for E/M codes without modifier")
        void bundlingViolationDetected() {
            ClaimLineItem highLevel = ClaimLineItem.builder()
                    .procedureCode("99215")
                    .chargedAmount(new BigDecimal("250.00"))
                    .quantity(1)
                    .serviceDate(LocalDate.of(2024, 3, 15))
                    .build();

            ClaimLineItem lowLevel = ClaimLineItem.builder()
                    .procedureCode("99213")
                    .chargedAmount(new BigDecimal("150.00"))
                    .quantity(1)
                    .serviceDate(LocalDate.of(2024, 3, 15))
                    .build();

            validClaim.setLineItems(new ArrayList<>(List.of(highLevel, lowLevel)));

            List<String> errors = claimsService.validateClaimForSubmission(validClaim);
            assertThat(errors).anyMatch(e -> e.contains("CCI bundling"));
        }

        @Test
        @DisplayName("Bundling violation resolved with modifier 25")
        void bundlingViolationResolvedWithModifier() {
            ClaimLineItem highLevel = ClaimLineItem.builder()
                    .procedureCode("99215")
                    .chargedAmount(new BigDecimal("250.00"))
                    .quantity(1)
                    .serviceDate(LocalDate.of(2024, 3, 15))
                    .build();

            ClaimLineItem lowLevel = ClaimLineItem.builder()
                    .procedureCode("99213")
                    .chargedAmount(new BigDecimal("150.00"))
                    .modifier("25")
                    .quantity(1)
                    .serviceDate(LocalDate.of(2024, 3, 15))
                    .build();

            validClaim.setLineItems(new ArrayList<>(List.of(highLevel, lowLevel)));

            List<String> errors = claimsService.validateClaimForSubmission(validClaim);
            assertThat(errors).noneMatch(e -> e.contains("CCI bundling"));
        }
    }

    // ---- Submission Flow Tests ----

    @Nested
    @DisplayName("Submission Workflow")
    class SubmissionTests {

        @Test
        @DisplayName("Successfully submit a valid DRAFT claim")
        void submitValidDraftClaim() {
            validClaim.setId("claim-1");
            validClaim.setStatus(ClaimStatus.DRAFT);

            when(claimRepository.findById("claim-1")).thenReturn(Optional.of(validClaim));
            when(claimRepository.save(any(Claim.class))).thenAnswer(inv -> inv.getArgument(0));

            Optional<Claim> result = claimsService.submitClaim("claim-1");

            assertThat(result).isPresent();
            assertThat(result.get().getStatus()).isEqualTo(ClaimStatus.SUBMITTED);
            assertThat(result.get().getSubmissionDate()).isEqualTo(LocalDate.now());
        }

        @Test
        @DisplayName("Cannot submit a claim that is already SUBMITTED")
        void cannotSubmitAlreadySubmittedClaim() {
            validClaim.setId("claim-1");
            validClaim.setStatus(ClaimStatus.SUBMITTED);

            when(claimRepository.findById("claim-1")).thenReturn(Optional.of(validClaim));

            assertThatThrownBy(() -> claimsService.submitClaim("claim-1"))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("SUBMITTED");
        }

        @Test
        @DisplayName("Submit returns empty for non-existent claim")
        void submitReturnsEmptyForMissingClaim() {
            when(claimRepository.findById("nope")).thenReturn(Optional.empty());

            Optional<Claim> result = claimsService.submitClaim("nope");
            assertThat(result).isEmpty();
        }
    }

    // ---- Adjudication Tests ----

    @Nested
    @DisplayName("Adjudication Processing")
    class AdjudicationTests {

        @Test
        @DisplayName("Adjudicate with allowed amount calculates patient responsibility")
        void adjudicateWithAllowedAmount() {
            validClaim.setId("claim-1");
            validClaim.setStatus(ClaimStatus.SUBMITTED);
            validClaim.setTotalCharged(new BigDecimal("150.00"));

            EligibilityResponse elig = EligibilityResponse.builder()
                    .patientId("PAT-001")
                    .payerId("PAYER-BCBS")
                    .coverageStatus(EligibilityResponse.CoverageStatus.ACTIVE)
                    .individualDeductible(new BigDecimal("1500.00"))
                    .individualDeductibleMet(new BigDecimal("1500.00")) // deductible fully met
                    .copayAmount(new BigDecimal("30.00"))
                    .coinsuranceRate(new BigDecimal("0.2000"))
                    .outOfPocketMax(new BigDecimal("6000.00"))
                    .outOfPocketMet(new BigDecimal("1800.00"))
                    .build();

            when(claimRepository.findById("claim-1")).thenReturn(Optional.of(validClaim));
            when(claimRepository.save(any(Claim.class))).thenAnswer(inv -> inv.getArgument(0));
            when(eligibilityService.getLatestEligibility("PAT-001", "PAYER-BCBS"))
                    .thenReturn(Optional.of(elig));

            Optional<Claim> result = claimsService.processAdjudication(
                    "claim-1", new BigDecimal("120.00"), "Processed per fee schedule");

            assertThat(result).isPresent();
            Claim adjudicated = result.get();
            assertThat(adjudicated.getStatus()).isEqualTo(ClaimStatus.ADJUDICATED);
            assertThat(adjudicated.getTotalAllowed()).isEqualByComparingTo("120.00");

            // Deductible is met, so patient owes: coinsurance (20% of 120 = 24) + copay (30) = 54
            assertThat(adjudicated.getPatientResponsibility()).isEqualByComparingTo("54.00");
            assertThat(adjudicated.getTotalPaid()).isEqualByComparingTo("66.00");
        }

        @Test
        @DisplayName("Adjudicate with zero allowed amount results in denial")
        void adjudicateWithZeroAllowedDenies() {
            validClaim.setId("claim-1");
            validClaim.setStatus(ClaimStatus.SUBMITTED);

            when(claimRepository.findById("claim-1")).thenReturn(Optional.of(validClaim));
            when(claimRepository.save(any(Claim.class))).thenAnswer(inv -> inv.getArgument(0));

            Optional<Claim> result = claimsService.processAdjudication(
                    "claim-1", BigDecimal.ZERO, "Not a covered benefit");

            assertThat(result).isPresent();
            assertThat(result.get().getStatus()).isEqualTo(ClaimStatus.DENIED);
            assertThat(result.get().getDenialReasonCode()).isNotNull();
        }

        @Test
        @DisplayName("Patient responsibility includes deductible when not fully met")
        void patientResponsibilityIncludesDeductible() {
            validClaim.setId("claim-1");
            validClaim.setStatus(ClaimStatus.SUBMITTED);
            validClaim.setTotalCharged(new BigDecimal("500.00"));

            EligibilityResponse elig = EligibilityResponse.builder()
                    .patientId("PAT-001")
                    .payerId("PAYER-BCBS")
                    .coverageStatus(EligibilityResponse.CoverageStatus.ACTIVE)
                    .individualDeductible(new BigDecimal("1500.00"))
                    .individualDeductibleMet(new BigDecimal("1200.00")) // 300 remaining
                    .copayAmount(BigDecimal.ZERO)
                    .coinsuranceRate(new BigDecimal("0.2000"))
                    .outOfPocketMax(new BigDecimal("6000.00"))
                    .outOfPocketMet(new BigDecimal("1200.00"))
                    .build();

            when(claimRepository.findById("claim-1")).thenReturn(Optional.of(validClaim));
            when(claimRepository.save(any(Claim.class))).thenAnswer(inv -> inv.getArgument(0));
            when(eligibilityService.getLatestEligibility("PAT-001", "PAYER-BCBS"))
                    .thenReturn(Optional.of(elig));

            Optional<Claim> result = claimsService.processAdjudication(
                    "claim-1", new BigDecimal("400.00"), "Allowed per schedule");

            assertThat(result).isPresent();
            Claim adj = result.get();

            // Deductible: min(300 remaining, 400 allowed) = 300
            // Coinsurance: 20% of (400 - 300) = 20
            // Total patient: 300 + 20 = 320
            assertThat(adj.getPatientResponsibility()).isEqualByComparingTo("320.00");
            assertThat(adj.getTotalPaid()).isEqualByComparingTo("80.00");
        }

        @Test
        @DisplayName("Patient responsibility capped at out-of-pocket maximum")
        void patientResponsibilityCappedAtOopMax() {
            validClaim.setId("claim-1");
            validClaim.setStatus(ClaimStatus.SUBMITTED);
            validClaim.setTotalCharged(new BigDecimal("50000.00"));

            EligibilityResponse elig = EligibilityResponse.builder()
                    .patientId("PAT-001")
                    .payerId("PAYER-BCBS")
                    .coverageStatus(EligibilityResponse.CoverageStatus.ACTIVE)
                    .individualDeductible(new BigDecimal("1500.00"))
                    .individualDeductibleMet(BigDecimal.ZERO) // full deductible remaining
                    .copayAmount(new BigDecimal("30.00"))
                    .coinsuranceRate(new BigDecimal("0.2000"))
                    .outOfPocketMax(new BigDecimal("6000.00"))
                    .outOfPocketMet(new BigDecimal("5500.00")) // only 500 remaining
                    .build();

            when(claimRepository.findById("claim-1")).thenReturn(Optional.of(validClaim));
            when(claimRepository.save(any(Claim.class))).thenAnswer(inv -> inv.getArgument(0));
            when(eligibilityService.getLatestEligibility("PAT-001", "PAYER-BCBS"))
                    .thenReturn(Optional.of(elig));

            Optional<Claim> result = claimsService.processAdjudication(
                    "claim-1", new BigDecimal("40000.00"), "Inpatient surgery");

            assertThat(result).isPresent();
            Claim adj = result.get();

            // Without cap: deductible(1500) + coinsurance(20% of 38500=7700) + copay(30) = 9230
            // But remaining OOP is only 500, so patient pays 500
            assertThat(adj.getPatientResponsibility()).isEqualByComparingTo("500.00");
            assertThat(adj.getTotalPaid()).isEqualByComparingTo("39500.00");
        }
    }

    // ---- Denial and Appeal Tests ----

    @Nested
    @DisplayName("Denial and Appeal Handling")
    class DenialAppealTests {

        @Test
        @DisplayName("Appeal a denied claim changes status to APPEALED")
        void appealDeniedClaim() {
            validClaim.setId("claim-1");
            validClaim.setStatus(ClaimStatus.DENIED);
            validClaim.setDenialReasonCode("CO-4");
            validClaim.setAdjudicationNotes("Procedure not covered");

            when(claimRepository.findById("claim-1")).thenReturn(Optional.of(validClaim));
            when(claimRepository.save(any(Claim.class))).thenAnswer(inv -> inv.getArgument(0));

            Optional<Claim> result = claimsService.appealClaim("claim-1", "Medical necessity documentation attached");

            assertThat(result).isPresent();
            assertThat(result.get().getStatus()).isEqualTo(ClaimStatus.APPEALED);
            assertThat(result.get().getDenialReasonCode()).isNull();
            assertThat(result.get().getAdjudicationNotes()).contains("[APPEAL]");
            assertThat(result.get().getAdjudicationNotes()).contains("Medical necessity");
        }

        @Test
        @DisplayName("Cannot appeal a non-denied claim")
        void cannotAppealNonDeniedClaim() {
            validClaim.setId("claim-1");
            validClaim.setStatus(ClaimStatus.PAID);

            when(claimRepository.findById("claim-1")).thenReturn(Optional.of(validClaim));

            assertThatThrownBy(() -> claimsService.appealClaim("claim-1", "reason"))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("DENIED");
        }
    }

    // ---- Eligibility Integration Tests ----

    @Nested
    @DisplayName("Eligibility Check Integration")
    class EligibilityTests {

        @Test
        @DisplayName("Adjudication without eligibility on file assigns full cost to patient")
        void noEligibilityMeansPatientPays() {
            validClaim.setId("claim-1");
            validClaim.setStatus(ClaimStatus.SUBMITTED);
            validClaim.setTotalCharged(new BigDecimal("200.00"));

            when(claimRepository.findById("claim-1")).thenReturn(Optional.of(validClaim));
            when(claimRepository.save(any(Claim.class))).thenAnswer(inv -> inv.getArgument(0));
            when(eligibilityService.getLatestEligibility(any(), any())).thenReturn(Optional.empty());

            Optional<Claim> result = claimsService.processAdjudication(
                    "claim-1", new BigDecimal("180.00"), "No eligibility");

            assertThat(result).isPresent();
            assertThat(result.get().getPatientResponsibility()).isEqualByComparingTo("180.00");
            assertThat(result.get().getTotalPaid()).isEqualByComparingTo("0.00");
        }
    }
}
