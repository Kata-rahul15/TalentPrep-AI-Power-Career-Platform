package com.talentprep.payment.repository;

import com.talentprep.payment.entity.Plan;
import com.talentprep.payment.entity.enums.PlanCode;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PlanRepository extends JpaRepository<Plan, UUID> {
    Optional<Plan> findByPlanCode(PlanCode planCode);
    List<Plan> findAllByActiveTrueOrderByAmountMinorAsc();
    List<Plan> findAllByOrderByAmountMinorAsc();
}
