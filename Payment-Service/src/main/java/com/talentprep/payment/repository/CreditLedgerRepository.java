package com.talentprep.payment.repository;

import com.talentprep.payment.entity.CreditLedgerEntry;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface CreditLedgerRepository extends JpaRepository<CreditLedgerEntry, UUID> {

    Optional<CreditLedgerEntry> findByIdempotencyKey(String idempotencyKey);

    Page<CreditLedgerEntry> findAllByUserIdOrderByCreatedAtDesc(UUID userId, Pageable pageable);

    @Query("SELECT COALESCE(SUM(c.amount), 0) FROM CreditLedgerEntry c WHERE c.userId = :userId")
    long sumBalanceByUserId(@Param("userId") UUID userId);
}
