package com.sentineledge.management.dto;
import java.time.LocalDateTime;

// for GET /api/public/threat-feed

public record AnonymizedThreatDto(
        String attackType,
        String severity,
        Double confidence,
        Integer targetPort,
        Double packetRate,
        LocalDateTime detectedAt
) {}