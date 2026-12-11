package com.Application.AuthService.Entity;

import jakarta.persistence.*;
import lombok.*;

import java.sql.Timestamp;
import java.time.Instant;

@Entity
@Table(name = "auth_admin_audit_logs", indexes = {
        @Index(name = "idx_auth_audit_created", columnList = "created_at DESC"),
        @Index(name = "idx_auth_audit_target", columnList = "target_user_id, created_at DESC")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AuthAdminAuditLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "admin_user_id", nullable = false, length = 100)
    private String adminUserId;

    @Column(name = "admin_email", nullable = false, length = 255)
    private String adminEmail;

    @Column(name = "target_user_id", length = 100)
    private String targetUserId;

    @Column(name = "target_email", length = 255)
    private String targetEmail;

    @Column(nullable = false, length = 80)
    private String action;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String reason;

    @Column(nullable = false, length = 30)
    @Builder.Default
    private String result = "SUCCESS";

    @Column(columnDefinition = "TEXT")
    private String metadata;

    @Column(name = "created_at", nullable = false)
    private Timestamp createdAt;

    @PrePersist
    void onCreate() {
        if (createdAt == null) {
            createdAt = Timestamp.from(Instant.now());
        }
        if (result == null) {
            result = "SUCCESS";
        }
    }
}
