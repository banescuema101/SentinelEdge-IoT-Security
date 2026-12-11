package com.sentineledge.telemetry_ingestion_service.dto;

import lombok.Builder;
import lombok.Data;

// builder, ca sa pot da in fisierele din service
// build(). .. .   atunci cand dau return la un obiect de dto.
@Data
@Builder
public class PolicySyncResponse {
    private Integer policyVersion;
    private Double anomalyThreshold;
    private Integer maxConsecutiveAttacks;
    private Integer quarantineDurationSeconds;
    private String blockedPorts;
    private String deviceStatus;
}
// e ceea ce primeste un gateaway la GET /api/devices/sync-policy

