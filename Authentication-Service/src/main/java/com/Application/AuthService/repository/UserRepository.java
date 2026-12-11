package com.Application.AuthService.repository;

import com.Application.AuthService.Entity.AccountStatus;
import com.Application.AuthService.Entity.Role;
import com.Application.AuthService.Entity.UserEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;

@Repository
public interface UserRepository extends JpaRepository<UserEntity, Long> {

    Optional<UserEntity> findByEmail(String email);

    Boolean existsByEmail(String email);

    boolean existsByUsername(String username);

    Optional<UserEntity> findByUserId(String userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT u FROM UserEntity u WHERE u.userId = :userId")
    Optional<UserEntity> findByUserIdForUpdate(@Param("userId") String userId);

    @Query("""
            SELECT u FROM UserEntity u
            WHERE (:q IS NULL OR :q = ''
                   OR LOWER(u.email) LIKE LOWER(CONCAT('%', :q, '%'))
                   OR LOWER(u.username) LIKE LOWER(CONCAT('%', :q, '%'))
                   OR LOWER(u.userId) LIKE LOWER(CONCAT('%', :q, '%')))
            ORDER BY u.createdAt DESC
            """)
    List<UserEntity> searchDirectory(@Param("q") String query, Pageable pageable);

    @Query("""
            SELECT u FROM UserEntity u
            WHERE (:q IS NULL OR :q = ''
                   OR LOWER(u.email) LIKE LOWER(CONCAT('%', :q, '%'))
                   OR LOWER(u.username) LIKE LOWER(CONCAT('%', :q, '%'))
                   OR LOWER(u.userId) LIKE LOWER(CONCAT('%', :q, '%')))
              AND (:role IS NULL OR u.role = :role)
              AND (:status IS NULL OR COALESCE(u.status, com.Application.AuthService.Entity.AccountStatus.ACTIVE) = :status)
              AND (:planCode IS NULL OR :planCode = '' OR UPPER(COALESCE(u.planCode, 'FREE')) = UPPER(:planCode))
              AND (:fromTs IS NULL OR u.createdAt >= :fromTs)
              AND (:toTs IS NULL OR u.createdAt <= :toTs)
            """)
    Page<UserEntity> searchAdminUsers(
            @Param("q") String query,
            @Param("role") Role role,
            @Param("status") AccountStatus status,
            @Param("planCode") String planCode,
            @Param("fromTs") Timestamp fromTs,
            @Param("toTs") Timestamp toTs,
            Pageable pageable);

    @Query("SELECT COUNT(u) FROM UserEntity u WHERE COALESCE(u.status, com.Application.AuthService.Entity.AccountStatus.ACTIVE) = :status")
    long countByEffectiveStatus(@Param("status") AccountStatus status);

    long countByRole(Role role);

    @Query("""
            SELECT COUNT(u) FROM UserEntity u
            WHERE u.role = :role
              AND COALESCE(u.status, com.Application.AuthService.Entity.AccountStatus.ACTIVE) = :status
            """)
    long countByRoleAndEffectiveStatus(@Param("role") Role role, @Param("status") AccountStatus status);

    long countByCreatedAtGreaterThanEqual(Timestamp since);

    @Query("SELECT COUNT(u) FROM UserEntity u WHERE u.isAccountVerified = true")
    long countVerifiedUsers();

    @Query("SELECT UPPER(COALESCE(u.planCode, 'FREE')), COUNT(u) FROM UserEntity u GROUP BY UPPER(COALESCE(u.planCode, 'FREE'))")
    List<Object[]> countUsersByPlanCode();

    List<UserEntity> findAllByCreatedAtGreaterThanEqualOrderByCreatedAtAsc(Timestamp since);

    @Modifying
    @Query("UPDATE UserEntity u SET u.status = :status WHERE u.status IS NULL")
    int backfillNullStatus(@Param("status") AccountStatus status);
}
