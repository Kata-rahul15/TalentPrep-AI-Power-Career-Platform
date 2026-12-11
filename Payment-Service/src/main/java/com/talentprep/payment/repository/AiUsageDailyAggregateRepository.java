package com.talentprep.payment.repository;

import com.talentprep.payment.entity.AiUsageDailyAggregate;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AiUsageDailyAggregateRepository extends JpaRepository<AiUsageDailyAggregate, UUID> {

    Optional<AiUsageDailyAggregate> findByUsageDateAndUserIdAndSourceServiceAndProviderAndModel(
            LocalDate usageDate, UUID userId, String sourceService, String provider, String model);

    List<AiUsageDailyAggregate> findAllByUsageDateBetweenOrderByUsageDateDesc(LocalDate from, LocalDate to);
}
