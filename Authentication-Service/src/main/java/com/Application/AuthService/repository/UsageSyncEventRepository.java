package com.Application.AuthService.repository;

import com.Application.AuthService.Entity.UsageSyncEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface UsageSyncEventRepository extends JpaRepository<UsageSyncEvent, Long> {
    boolean existsByEventId(String eventId);
}
