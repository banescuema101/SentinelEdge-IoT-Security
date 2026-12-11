package com.sentineledge.telemetry_ingestion_service.dto;

public record TelemetryResponse(String device, String status, boolean policyUpdated, PolicySyncResponse latestPolicy) {
}
