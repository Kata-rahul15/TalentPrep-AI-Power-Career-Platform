package com.talentprep.payment.repository;

import com.talentprep.payment.entity.UsageBatchItem;
import com.talentprep.payment.entity.enums.UsageBatchItemStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface UsageBatchItemRepository extends JpaRepository<UsageBatchItem, UUID> {

    List<UsageBatchItem> findAllByBatchIdOrderByCreatedAtAsc(String batchId);

    List<UsageBatchItem> findAllByBatchIdAndProcessingStatusNot(String batchId, UsageBatchItemStatus status);

    boolean existsByUsageId(String usageId);
}
