package com.medvault.claims.repository;

import com.medvault.claims.model.Claim;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

@Repository
public interface ClaimRepository extends JpaRepository<Claim, String> {

    List<Claim> findByPatientIdOrderByServiceDateDesc(String patientId);

    List<Claim> findByStatus(Claim.ClaimStatus status);

    List<Claim> findByPayerId(String payerId);

    List<Claim> findByPayerIdAndStatus(String payerId, Claim.ClaimStatus status);

    @Query("SELECT c FROM Claim c WHERE "
            + "(:status IS NULL OR c.status = :status) "
            + "AND (:payerId IS NULL OR c.payerId = :payerId) "
            + "AND (:patientId IS NULL OR c.patientId = :patientId) "
            + "AND (CAST(:startDate AS date) IS NULL OR c.serviceDate >= :startDate) "
            + "AND (CAST(:endDate AS date) IS NULL OR c.serviceDate <= :endDate) "
            + "ORDER BY c.serviceDate DESC")
    List<Claim> findWithFilters(
            @Param("status") Claim.ClaimStatus status,
            @Param("payerId") String payerId,
            @Param("patientId") String patientId,
            @Param("startDate") LocalDate startDate,
            @Param("endDate") LocalDate endDate);

    @Query("SELECT SUM(c.totalPaid) FROM Claim c WHERE c.payerId = :payerId AND c.status = 'PAID' "
            + "AND c.serviceDate BETWEEN :startDate AND :endDate")
    BigDecimal sumPaidByPayerAndDateRange(
            @Param("payerId") String payerId,
            @Param("startDate") LocalDate startDate,
            @Param("endDate") LocalDate endDate);

    @Query("SELECT c.status, COUNT(c) FROM Claim c WHERE c.payerId = :payerId GROUP BY c.status")
    List<Object[]> countByPayerGroupedByStatus(@Param("payerId") String payerId);

    long countByStatusAndPayerId(Claim.ClaimStatus status, String payerId);
}
