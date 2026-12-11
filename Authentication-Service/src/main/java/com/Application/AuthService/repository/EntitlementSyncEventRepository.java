package com.Application.AuthService.repository;

import com.Application.AuthService.Entity.EntitlementSyncEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface EntitlementSyncEventRepository extends JpaRepository<EntitlementSyncEvent, Long> {
    boolean existsByEventId(String eventId);
}
