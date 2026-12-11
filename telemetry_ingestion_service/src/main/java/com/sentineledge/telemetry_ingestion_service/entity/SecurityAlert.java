package com.sentineledge.telemetry_ingestion_service.entity;

import com.sentineledge.telemetry_ingestion_service.entity.IoTDevice;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "security_alerts")
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class SecurityAlert {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "device_id", nullable = false)
    private IoTDevice device;

    @Column(name = "attack_type", nullable = false, length = 100)
    private String attackType;

    @Column(nullable = false)
    private Double confidence;

    @Column(nullable = false, length = 30)
    private String severity;

    @Column(name = "source_ip", nullable = false, length = 50)
    private String sourceIp;

    @Column(name = "target_port", nullable = false)
    private Integer targetPort;

    @Column(name = "packet_rate", nullable = false)
    private Double packetRate;

    @Column(name = "detected_at", nullable = false, updatable = false)
    @Builder.Default
    private LocalDateTime detectedAt = LocalDateTime.now();
}