package com.sentineledge.telemetry_ingestion_service.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "security_policies")
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class SecurityPolicy {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "policy_version", nullable = false, unique = true)
    private Integer policyVersion;

    @Column(name = "anomaly_threshold", nullable = false)
    private Double anomalyThreshold;

    @Column(name = "max_consecutive_attacks", nullable = false)
    private Integer maxConsecutiveAttacks;

    @Column(name = "quarantine_duration_seconds", nullable = false)
    private Integer quarantineDurationSeconds;

    @Column(name = "blocked_ports", nullable = false, length = 500)
    private String blockedPorts;

    @Column(name = "updated_at", nullable = false)
    @Builder.Default
    private LocalDateTime updatedAt = LocalDateTime.now();
}