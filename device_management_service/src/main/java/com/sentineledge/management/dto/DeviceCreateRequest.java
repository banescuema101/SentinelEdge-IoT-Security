package com.sentineledge.management.dto;

import jakarta.validation.constraints.NotBlank;

public record DeviceCreateRequest(
        @NotBlank String deviceIdentifier
) {}