package com.mobility.mseok.domain.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AdminPasswordIdentityRequestCreate(@NotBlank @Size(max = 50) String loginId) {
}
