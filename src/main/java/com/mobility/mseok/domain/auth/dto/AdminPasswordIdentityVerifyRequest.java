package com.mobility.mseok.domain.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AdminPasswordIdentityVerifyRequest(@NotBlank @Size(max = 36) String authRequestId) {
}
