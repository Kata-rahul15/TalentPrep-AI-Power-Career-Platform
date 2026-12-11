package com.Application.AuthService.Entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "tbl_users")
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class UserEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;


    @Column(nullable = false, unique = true)
    private String email;

    @Column(nullable = false, unique = true)
    private String username;

    @Column(unique = true)
    private String userId;

    @Column(nullable = true)
    private String password;

    private Boolean isAccountVerified;

    @Enumerated(EnumType.STRING)
    private Role role;

    @Enumerated(EnumType.STRING)
    private AuthProvider provider;

    @Enumerated(EnumType.STRING)
    @Column(length = 30)
    @Builder.Default
    private AccountStatus status = AccountStatus.ACTIVE;

    @Column(name = "status_reason", columnDefinition = "TEXT")
    private String statusReason;

    @Column(name = "status_updated_at")
    private Timestamp statusUpdatedAt;

    @Column(name = "last_login_at")
    private Timestamp lastLoginAt;

    @Column(name = "deleted_at")
    private Timestamp deletedAt;

    @Column(name = "plan_code", length = 50)
    private String planCode;

    @Column(name = "entitlement_version")
    private Long entitlementVersion;

    @Column(name = "entitlement_expires_at")
    private Timestamp entitlementExpiresAt;

    @Column(name = "ai_requests_used")
    @Builder.Default
    private Long aiRequestsUsed = 0L;

    @Column(name = "ai_tokens_used")
    @Builder.Default
    private Long aiTokensUsed = 0L;

    @Column(name = "ai_cost_usd", precision = 18, scale = 8)
    @Builder.Default
    private BigDecimal aiCostUsd = BigDecimal.ZERO;

    @Column(name = "usage_period_start")
    private Timestamp usagePeriodStart;

    @Column(name = "usage_period_end")
    private Timestamp usagePeriodEnd;

    @Column(name = "usage_sync_version")
    @Builder.Default
    private Long usageSyncVersion = 0L;

    @Column(name = "resume_uploads_used")
    @Builder.Default
    private Integer resumeUploadsUsed = 0;

    @Column(name = "interview_sessions_used")
    @Builder.Default
    private Integer interviewSessionsUsed = 0;

    @Column(name = "resume_quota_limit")
    @Builder.Default
    private Integer resumeQuotaLimit = 3;

    @Column(name = "interview_quota_limit")
    @Builder.Default
    private Integer interviewQuotaLimit = 3;

    @CreationTimestamp
    private Timestamp createdAt;

    @UpdateTimestamp
    private Timestamp updatedAt;

    @OneToMany(
            mappedBy = "user",
            cascade = CascadeType.ALL,
            orphanRemoval = true,
            fetch = FetchType.LAZY
    )
    @Builder.Default
    private List<RefreshToken> refreshToken = new ArrayList<>();

    public AccountStatus effectiveStatus() {
        return status != null ? status : AccountStatus.ACTIVE;
    }

    @PrePersist
    void ensureDefaults() {
        if (status == null) {
            status = AccountStatus.ACTIVE;
        }
        if (planCode == null || planCode.isBlank()) {
            planCode = "FREE";
        }
        if (aiRequestsUsed == null) aiRequestsUsed = 0L;
        if (aiTokensUsed == null) aiTokensUsed = 0L;
        if (aiCostUsd == null) aiCostUsd = BigDecimal.ZERO;
        if (usageSyncVersion == null) usageSyncVersion = 0L;
    }

}