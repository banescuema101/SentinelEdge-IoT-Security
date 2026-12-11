package com.sentineledge.telemetry_ingestion_service.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "iot_devices")
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class IoTDevice {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "device_identifier", nullable = false, unique = true)
    private String deviceIdentifier;

    @Column(name = "api_key_hash", nullable = false, unique = true)
    private String apiKeyHash;

    // aici am schimbat putin fata de entitatea IoTDevice din device_management_service.
    @Column(name = "company_id", nullable = false)
    private UUID companyId;

    @Column(nullable = false, length = 30)
    @Builder.Default
    private String status = "ACTIVE";

    @Column(name = "consecutive_attacks", nullable = false)
    @Builder.Default
    private Integer consecutiveAttacks = 0;

    @Column(name = "quarantine_count", nullable = false)
    @Builder.Default
    private Integer quarantineCount = 0;

    @Column(name = "current_policy_version", nullable = false)
    private Integer currentPolicyVersion;

    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private LocalDateTime createdAt = LocalDateTime.now();
}