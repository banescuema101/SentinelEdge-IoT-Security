package com.sentineledge.management.dto;

import java.util.UUID;

public record DeviceCreateResponse(
        UUID id,
        String deviceIdentifier,
        String apiKey,
        String status,
        Integer currentPolicyVersion
) {}