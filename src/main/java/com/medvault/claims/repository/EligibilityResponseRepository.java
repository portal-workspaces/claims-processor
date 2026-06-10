package com.medvault.claims.repository;

import com.medvault.claims.model.EligibilityResponse;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface EligibilityResponseRepository extends JpaRepository<EligibilityResponse, String> {

    Optional<EligibilityResponse> findFirstByPatientIdAndPayerIdOrderByVerifiedAtDesc(
            String patientId, String payerId);
}
