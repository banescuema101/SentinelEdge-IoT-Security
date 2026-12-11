package com.sentineledge.management.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record PolicyUpdateRequest(
        @NotNull Double anomalyThreshold,
        @NotNull Integer maxConsecutiveAttacks,
        @NotNull Integer quarantineDurationSeconds,
        @NotBlank String blockedPorts
) {}