package com.talentprep.payment.repository;

import com.talentprep.payment.entity.SubscriptionEntitlement;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface SubscriptionEntitlementRepository extends JpaRepository<SubscriptionEntitlement, UUID> {

    Optional<SubscriptionEntitlement> findByUserId(UUID userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT e FROM SubscriptionEntitlement e WHERE e.userId = :userId")
    Optional<SubscriptionEntitlement> findByUserIdForUpdate(@Param("userId") UUID userId);
}
