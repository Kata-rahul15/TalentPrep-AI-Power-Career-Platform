package com.talentprep.payment.repository;

import com.talentprep.payment.entity.QuotaReservation;
import com.talentprep.payment.entity.enums.FeatureKey;
import com.talentprep.payment.entity.enums.QuotaReservationStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface QuotaReservationRepository extends JpaRepository<QuotaReservation, UUID> {

    Optional<QuotaReservation> findByUserIdAndFeatureKeyAndIdempotencyKey(
            UUID userId, FeatureKey featureKey, String idempotencyKey);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM QuotaReservation r WHERE r.id = :id")
    Optional<QuotaReservation> findByIdForUpdate(@Param("id") UUID id);

    List<QuotaReservation> findTop100ByStatusAndExpiresAtBefore(QuotaReservationStatus status, Instant now);
}
