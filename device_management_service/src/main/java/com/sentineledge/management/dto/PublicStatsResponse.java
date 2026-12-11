package com.sentineledge.management.dto;

import java.util.Map;

public record PublicStatsResponse(
        long totalProtectedCompanies,
        long totalActiveDevices,
        long totalQuarantinedDevices,
        long totalBlockedAttacks,
        Map<String, Long> attacksByType
) {}