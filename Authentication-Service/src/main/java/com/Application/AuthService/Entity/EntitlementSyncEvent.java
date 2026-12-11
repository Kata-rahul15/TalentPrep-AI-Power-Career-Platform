package com.Application.AuthService.Entity;

import jakarta.persistence.*;
import lombok.*;

import java.sql.Timestamp;
import java.time.Instant;

@Entity
@Table(name = "auth_entitlement_events")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class EntitlementSyncEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "event_id", nullable = false, unique = true, length = 150)
    private String eventId;

    @Column(name = "user_id", nullable = false, length = 100)
    private String userId;

    @Column(name = "event_type", nullable = false, length = 80)
    private String eventType;

    @Column(name = "plan_code", nullable = false, length = 50)
    private String planCode;

    @Column(name = "entitlement_version", nullable = false)
    private Long entitlementVersion;

    @Column(name = "processed_at", nullable = false)
    private Timestamp processedAt;

    @PrePersist
    void onCreate() {
        if (processedAt == null) {
            processedAt = Timestamp.from(Instant.now());
        }
    }
}
