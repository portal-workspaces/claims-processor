package com.medvault.claims.controller;

import com.medvault.claims.model.Claim;
import com.medvault.claims.model.EligibilityResponse;
import com.medvault.claims.service.ClaimsService;
import com.medvault.claims.service.EligibilityService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
@Tag(name = "Claims", description = "Insurance claims processing endpoints")
public class ClaimsController {

    private final ClaimsService claimsService;
    private final EligibilityService eligibilityService;

    // ---- Claim CRUD ----

    @PostMapping("/claims")
    @Operation(summary = "Create a new claim in DRAFT status")
    public ResponseEntity<Claim> createClaim(@Valid @RequestBody Claim claim) {
        Claim created = claimsService.createClaim(claim);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping("/claims/{id}")
    @Operation(summary = "Get a claim by ID")
    public ResponseEntity<Claim> getClaim(@PathVariable String id) {
        return claimsService.findById(id)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @GetMapping("/claims")
    @Operation(summary = "List claims with optional filters")
    public ResponseEntity<List<Claim>> listClaims(
            @RequestParam(required = false) Claim.ClaimStatus status,
            @RequestParam(required = false) String payerId,
            @RequestParam(required = false) String patientId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {

        List<Claim> claims = claimsService.findClaims(status, payerId, patientId, startDate, endDate);
        return ResponseEntity.ok(claims);
    }

    @PutMapping("/claims/{id}")
    @Operation(summary = "Update a claim that is still in DRAFT status")
    public ResponseEntity<Claim> updateClaim(@PathVariable String id, @Valid @RequestBody Claim claim) {
        return claimsService.updateDraftClaim(id, claim)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    // ---- Workflow actions ----

    @PostMapping("/claims/{id}/submit")
    @Operation(summary = "Submit a DRAFT claim for processing")
    public ResponseEntity<Claim> submitClaim(@PathVariable String id) {
        return claimsService.submitClaim(id)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @PostMapping("/claims/{id}/appeal")
    @Operation(summary = "Appeal a DENIED claim")
    public ResponseEntity<Claim> appealClaim(
            @PathVariable String id,
            @RequestParam(required = false) String reason) {
        return claimsService.appealClaim(id, reason)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    // ---- Patient-centric ----

    @GetMapping("/patients/{patientId}/claims")
    @Operation(summary = "List all claims for a patient")
    public ResponseEntity<List<Claim>> getPatientClaims(@PathVariable String patientId) {
        List<Claim> claims = claimsService.findByPatientId(patientId);
        return ResponseEntity.ok(claims);
    }

    // ---- Eligibility ----

    @PostMapping("/eligibility/verify")
    @Operation(summary = "Verify insurance eligibility for a patient/payer combination")
    public ResponseEntity<EligibilityResponse> verifyEligibility(
            @RequestParam String patientId,
            @RequestParam String payerId,
            @RequestParam(required = false) String procedureCode) {
        EligibilityResponse response = eligibilityService.verifyEligibility(patientId, payerId, procedureCode);
        return ResponseEntity.ok(response);
    }
}
