package com.Application.AuthService.repository;

import com.Application.AuthService.Entity.AuthAdminAuditLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface AuthAdminAuditLogRepository extends JpaRepository<AuthAdminAuditLog, Long> {

    @Query("""
            SELECT a FROM AuthAdminAuditLog a
            WHERE (:action IS NULL OR :action = '' OR UPPER(a.action) = UPPER(:action))
              AND (:targetUserId IS NULL OR :targetUserId = '' OR a.targetUserId = :targetUserId)
              AND (:q IS NULL OR :q = ''
                   OR LOWER(a.adminEmail) LIKE LOWER(CONCAT('%', :q, '%'))
                   OR LOWER(COALESCE(a.targetEmail, '')) LIKE LOWER(CONCAT('%', :q, '%'))
                   OR LOWER(a.action) LIKE LOWER(CONCAT('%', :q, '%'))
                   OR LOWER(a.reason) LIKE LOWER(CONCAT('%', :q, '%')))
            ORDER BY a.createdAt DESC
            """)
    Page<AuthAdminAuditLog> searchLogs(
            @Param("q") String query,
            @Param("action") String action,
            @Param("targetUserId") String targetUserId,
            Pageable pageable);
}
