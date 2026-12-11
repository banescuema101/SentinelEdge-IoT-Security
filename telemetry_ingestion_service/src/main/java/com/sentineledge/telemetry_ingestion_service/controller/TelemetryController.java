package com.sentineledge.telemetry_ingestion_service.controller;

import com.sentineledge.telemetry_ingestion_service.dto.PolicySyncResponse;
import com.sentineledge.telemetry_ingestion_service.dto.TelemetryRequest;
import com.sentineledge.telemetry_ingestion_service.dto.TelemetryResponse;
import com.sentineledge.telemetry_ingestion_service.entity.IoTDevice;
import com.sentineledge.telemetry_ingestion_service.service.TelemetryService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

// for @AuthenticationPrincipal
import org.springframework.security.core.annotation.AuthenticationPrincipal;

// RestController automat ii spune lui Spring sa transforme
// by default obiectele returnate - Map sau PolicySyncResponse
// in text JSON folosind jackson.

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class TelemetryController {
    private final TelemetryService telemetryService;

    @PostMapping("/telemetry")
    public ResponseEntity<TelemetryResponse> ingestTelemetry(@AuthenticationPrincipal IoTDevice authenticatedDevice, @RequestBody TelemetryRequest request) {
        return ResponseEntity.ok(telemetryService.processTelemetry(authenticatedDevice, request));
    }

    @GetMapping("/devices/sync-policy")
    public ResponseEntity<PolicySyncResponse> syncPolicy(@AuthenticationPrincipal IoTDevice authenticatedDevice) {
        return ResponseEntity.ok(telemetryService.syncPolicy(authenticatedDevice));
    }
}
