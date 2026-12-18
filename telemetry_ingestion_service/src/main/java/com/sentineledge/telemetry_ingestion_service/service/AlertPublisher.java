package com.sentineledge.telemetry_ingestion_service.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Instant;

@Slf4j
@Service
@RequiredArgsConstructor
public class AlertPublisher {
    public final String ALERTS_CHANNEL = "alerts-channel";
    private final StringRedisTemplate redisTemplate;

    public void publishAlert(String deviceId, String status, String reason) {
        String alertPayload = String.format(
                "{\"deviceId\":\"%s\",\"status\":\"%s\",\"reason\":\"%s\",\"timestamp\":\"%s\"}",
                escapeValue(deviceId),
                escapeValue(status),
                escapeValue(reason),
                Instant.now()
        );
        redisTemplate.convertAndSend(ALERTS_CHANNEL, alertPayload);
        log.info("Published alert to {}: {}",  ALERTS_CHANNEL, alertPayload);
    }
    private String escapeValue(String value) {
        if (value == null) {
            return "";
        }
        // Doubling the backslash (\ -> \\)
        // And I escape the double quotes (" -> \")
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
