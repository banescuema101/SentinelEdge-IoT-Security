package com.sentineledge.management.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

public record CompanyCreateRequest(@NotBlank String name,
                                   @NotBlank String cui,
                                   @NotBlank String industry,
                                   @NotBlank @Email String email) {
}
