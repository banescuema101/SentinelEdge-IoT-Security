package com.sentineledge.management.dto;

import java.util.UUID;

public record UserProfileResponse(
        UUID id,
        String keycloakId,
        String email,
        String role,
        UUID companyId,
        String companyName,
        String companyStatus
) {}