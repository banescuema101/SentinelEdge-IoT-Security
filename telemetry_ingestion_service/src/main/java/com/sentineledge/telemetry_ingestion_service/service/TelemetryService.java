package com.sentineledge.telemetry_ingestion_service.service;

import com.sentineledge.telemetry_ingestion_service.dto.PolicySyncResponse;
import com.sentineledge.telemetry_ingestion_service.dto.TelemetryRequest;
import com.sentineledge.telemetry_ingestion_service.dto.TelemetryResponse;
import com.sentineledge.telemetry_ingestion_service.entity.IoTDevice;
import com.sentineledge.telemetry_ingestion_service.entity.SecurityAlert;
import com.sentineledge.telemetry_ingestion_service.entity.SecurityPolicy;
import com.sentineledge.telemetry_ingestion_service.repository.IoTDeviceRepository;
import com.sentineledge.telemetry_ingestion_service.repository.SecurityAlertRepository;
import com.sentineledge.telemetry_ingestion_service.repository.SecurityPolicyRepository;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class TelemetryService {
    private final IoTDeviceRepository deviceRepository;
    private final SecurityPolicyRepository policyRepository;
    private final SecurityAlertRepository alertRepository;
    // atasez cele 3 repository-uri, precum si mini serviciul meu creat anterior, cu redis
    private final RedisCoordinationService redisService;

    // I also inject the alertPublisher here:
    private final AlertPublisher alertPublisher;
    // When setting the device's status on AUTO_QUARANTINED, I will call:
    // alertPublisher.publishAlert()

    @Transactional
    public PolicySyncResponse syncPolicy(IoTDevice authenticatedDevice) {
        SecurityPolicy activePolicy = getActivePolicy();
        IoTDevice device = deviceRepository.findById(authenticatedDevice.getId()).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Device not found"));

        // daca device-ul NU detine aceeasi veriune de politica de securitate precum cea curenta in sistem,
        // fac actualizarea si salvez in repository.
        if (!activePolicy.getPolicyVersion().equals(device.getCurrentPolicyVersion())) {
            device.setCurrentPolicyVersion(activePolicy.getPolicyVersion());
            deviceRepository.save(device);
        }
        return PolicySyncResponse.builder().policyVersion(activePolicy.getPolicyVersion()).anomalyThreshold(activePolicy.getAnomalyThreshold()).maxConsecutiveAttacks(activePolicy.getMaxConsecutiveAttacks()).quarantineDurationSeconds(activePolicy.getQuarantineDurationSeconds()).blockedPorts(activePolicy.getBlockedPorts()).deviceStatus(device.getStatus()).build();
    }

    public TelemetryResponse processTelemetry(IoTDevice authenticatedDevice, TelemetryRequest request) {
        if ("BANNED".equals(authenticatedDevice.getStatus())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "The device is permanently BANNED");
        }
        if (redisService.isDeviceInQuarantine(authenticatedDevice.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Device is currently auto-quarantined");
        }

        // 2) in acest moment, voi achizitiona lock-ul distribuit in Redis (3 incercari)
        String lockToken = acquireLockWithRetry(authenticatedDevice.getId());
        if (lockToken == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Device telemetry is concurrently processed");
        }

        try {
            // 3) recitesc starea, acum sub protectia lock-ului:
            IoTDevice device = deviceRepository.findById(authenticatedDevice.getId()).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Device not found"));

            if ("BANNED".equals(device.getStatus())) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "The device is permanently BANNED");
            }
            // Daca era in AUTO_QUARANTINED in Baza de date, dar TTL-ul din Redis a expirat ->
            // auto-healing:
            if ("AUTO_QUARANTINED".equals(device.getStatus()) && !redisService.isDeviceInQuarantine(device.getId())) {
                device.setStatus("ACTIVE");
                deviceRepository.save(device);
            }
            // acum ce se executa mai jos e doar in cazul in care device-ul e activ si poate
            // trimite telemetrie in platforma si popula SecurityPolicy
            SecurityPolicy policy = getActivePolicy();

            // Verific daca politica s-a schimbat fata de versiunea cunoscuta inainte
            boolean isOutdated = !policy.getPolicyVersion().equals(device.getCurrentPolicyVersion());
            if (isOutdated) {
                // daca era veche la nivel de device, atunci ii atribui versiunea noua.
                device.setCurrentPolicyVersion(policy.getPolicyVersion());
            }

            boolean isNormal = isNormalTraffic(request, policy);
            // vad daca traficul e normal sau e anomalie:
            if (isNormal) {
                device.setConsecutiveAttacks(0);
                deviceRepository.save(device);
                // apelez functia de creare a unui raspuns.
                return buildTelemetryResponse(device, policy, isOutdated, "Telemetry accepted. Consecutive attacks reset.");
            }

            // si in functie de gradul de severitate al anomaliei,
            // vom lua diverse decizi
            String severity;
            if (request.getSeverity() != null) {
                severity = request.getSeverity().toUpperCase();
            } else {
                severity = "MEDIUM";
            }
            // este anomalie -> salvez alerta in SECURITY_ALERTS
            SecurityAlert alert = SecurityAlert.builder()
                    .device(device)
                    .attackType(request.getAttackType())
                    .confidence(request.getConfidence() != null ? request.getConfidence() : 0.0)
                    .severity(severity)
                    .sourceIp(request.getSourceIp() != null ? request.getSourceIp() : "0.0.0.0")
                    .targetPort(request.getTargetPort() != null ? request.getTargetPort() : 0)
                    .packetRate(request.getPacketRate() != null ? request.getPacketRate() : 0.0)
                    .detectedAt(LocalDateTime.now())
                    .build();
            alertRepository.save(alert);

            // incrementez contorul de atacuri consecutive.
            // daca traficul prezinta o anomalie, atunci
            // a).1 cresc contorul consecutiveAttacks:
            int newConsecutive = device.getConsecutiveAttacks() + 1;
            device.setConsecutiveAttacks(newConsecutive);

            // partea de escaladare:
            if ("CRITICAL".equals(severity)) {
                device.setStatus("BANNED");
                appendPortToPolicy(policy, request.getTargetPort());
                deviceRepository.save(device);
                // And I will publish the alert:
                alertPublisher.publishAlert(device.getDeviceIdentifier(), "BANNED", "CRITICAL attack detected on port " + request.getTargetPort());
                return buildTelemetryResponse(device, policy, isOutdated, "CRITICAL attack detected. Device permanently BANNED and target port blocked.");
//                return "CRITICAL attack detected. Device permanently BANNED and target port blocked.";
            }
            if ("HIGH".equals(severity) || newConsecutive >= policy.getMaxConsecutiveAttacks()) {
                int newQuarantineCount = device.getQuarantineCount() + 1;
                device.setQuarantineCount(newQuarantineCount);
                device.setConsecutiveAttacks(0);

                if (newQuarantineCount >= 3) {
                    device.setStatus("BANNED");
                    deviceRepository.save(device);
                    alertPublisher.publishAlert(
                            device.getDeviceIdentifier(),
                            "BANNED",
                            "Repeated quarantines exceeded limit (" + newQuarantineCount + ")"
                    );
                    return buildTelemetryResponse(device, policy, isOutdated, "Repeated quarantines exceeded limit. Device permanently BANNED.");
//                    return "Repeated quarantines exceeded limit. Device permanently BANNED.";
                }

                device.setStatus("AUTO_QUARANTINED");
                deviceRepository.save(device);
                redisService.putDeviceInQuarantine(device.getId(), policy.getQuarantineDurationSeconds());
                alertPublisher.publishAlert(
                        device.getDeviceIdentifier(),
                        "AUTO_QUARANTINED",
                        "Threshold exceeded (" + policy.getQuarantineDurationSeconds() + "s quarantine)"
                );
                return buildTelemetryResponse(device, policy, isOutdated, "Threshold exceeded. Device placed in AUTO_QUARANTINED for "
                        + policy.getQuarantineDurationSeconds() + "s.");
//                return "Threshold exceeded. Device placed in AUTO_QUARANTINED for "
//                        + policy.getQuarantineDurationSeconds() + "s.";
            }
            deviceRepository.save(device);
            return buildTelemetryResponse(device, policy, isOutdated, "Alert logged (" + severity + "). Device remains ACTIVE ("
                    + newConsecutive + "/" + policy.getMaxConsecutiveAttacks() + ").");
//            return "Alert logged (" + severity + "). Device remains ACTIVE ("
//                    + newConsecutive + "/" + policy.getMaxConsecutiveAttacks() + ").";

        } finally {
            // In finally eliberez mereu LOCK-ul
            redisService.releaseDeviceLock(authenticatedDevice.getId(), lockToken);
        }
    }

    // si finally, functia buildTelemetryResponse:
    private TelemetryResponse buildTelemetryResponse(IoTDevice device, SecurityPolicy policy, boolean policyUpdated, String statusMessage) {
        PolicySyncResponse latest;
        if (!policyUpdated) {
            latest = null;
        } else {
            latest = PolicySyncResponse.builder().policyVersion(policy.getPolicyVersion()).anomalyThreshold(policy.getAnomalyThreshold()).maxConsecutiveAttacks(policy.getMaxConsecutiveAttacks()).quarantineDurationSeconds(policy.getQuarantineDurationSeconds()).blockedPorts(policy.getBlockedPorts()).deviceStatus(device.getStatus()).build();
        }
        return new TelemetryResponse(device.getDeviceIdentifier(), statusMessage, policyUpdated, latest);
    }


    private String acquireLockWithRetry(java.util.UUID deviceId) {
        for (int i = 0; i < 3; i++) {
            // daca nu nu sterge nimeni cheia lock:device:deviceId, se va sterge oricum
            // by default dupa 5 secunde, sa nu blochez flow-ul.
            String token = redisService.tryAcquireDeviceLock(deviceId, Duration.ofSeconds(5));
            if (token != null) {
                return token;
            }
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            }
        }
        return null;
    }

    private boolean isNormalTraffic(TelemetryRequest request, SecurityPolicy policy) {
        String type = request.getAttackType();
        if (type == null || type.isBlank() || "NORMAL".equalsIgnoreCase(type) || "BENIGN".equalsIgnoreCase(type)) {
            return true;
        }
        double confidence = request.getConfidence() != null ? request.getConfidence() : 0.0;
        return confidence <= policy.getAnomalyThreshold();
    }

    private SecurityPolicy getActivePolicy() {
        return policyRepository.findTopByOrderByPolicyVersionDesc()
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.INTERNAL_SERVER_ERROR, "No security policy configured in database"));
    }

    private void appendPortToPolicy(SecurityPolicy policy, Integer targetPort) {
        if (targetPort == null || targetPort <= 0) {
            return;
        }
        String currentPorts = policy.getBlockedPorts() != null ? policy.getBlockedPorts() : "[]";
        String portStr = String.valueOf(targetPort);
        if (!currentPorts.contains(portStr)) {
            String updated = currentPorts.endsWith("]")
                    ? currentPorts.substring(0, currentPorts.length() - 1)
                    + (currentPorts.length() > 2 ? ", " : "") + portStr + "]"
                    : "[" + portStr + "]";
            policy.setBlockedPorts(updated);
            policy.setUpdatedAt(LocalDateTime.now());
            policyRepository.save(policy);
        }
    }

}
