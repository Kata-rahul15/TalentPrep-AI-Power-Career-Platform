package com.talentprep.payment.repository;

import com.talentprep.payment.entity.BillingProfile;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface BillingProfileRepository extends JpaRepository<BillingProfile, UUID> {
    Optional<BillingProfile> findByUserId(UUID userId);
}
