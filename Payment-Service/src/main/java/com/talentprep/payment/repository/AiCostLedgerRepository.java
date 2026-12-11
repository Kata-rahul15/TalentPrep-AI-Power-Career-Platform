package com.talentprep.payment.repository;

import com.talentprep.payment.entity.AiCostLedgerEntry;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AiCostLedgerRepository extends JpaRepository<AiCostLedgerEntry, UUID> {

    boolean existsByUsageId(String usageId);

    Optional<AiCostLedgerEntry> findByUsageId(String usageId);

    List<AiCostLedgerEntry> findAllByBatchId(String batchId);

    long countByUserId(UUID userId);
}
