package com.talentprep.payment.repository;

import com.talentprep.payment.entity.AdminAuditLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.UUID;

public interface AdminAuditLogRepository extends JpaRepository<AdminAuditLog, UUID> {
    Page<AdminAuditLog> findAllByOrderByCreatedAtDesc(Pageable pageable);
    Page<AdminAuditLog> findAllByTargetUserIdOrderByCreatedAtDesc(UUID targetUserId, Pageable pageable);

    @Query("""
            SELECT a FROM AdminAuditLog a
            WHERE (:action IS NULL OR :action = '' OR UPPER(a.action) = UPPER(:action))
              AND (:targetUserId IS NULL OR a.targetUserId = :targetUserId)
              AND (:q IS NULL OR :q = ''
                   OR LOWER(COALESCE(a.adminEmail, '')) LIKE LOWER(CONCAT('%', :q, '%'))
                   OR LOWER(a.action) LIKE LOWER(CONCAT('%', :q, '%'))
                   OR LOWER(a.reason) LIKE LOWER(CONCAT('%', :q, '%')))
            ORDER BY a.createdAt DESC
            """)
    Page<AdminAuditLog> searchLogs(
            @Param("q") String query,
            @Param("action") String action,
            @Param("targetUserId") UUID targetUserId,
            Pageable pageable);
}
