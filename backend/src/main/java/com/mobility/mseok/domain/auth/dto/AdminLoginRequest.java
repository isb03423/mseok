package com.mobility.mseok.domain.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AdminLoginRequest(
        @Schema(example = "admin01") @NotBlank @Size(max = 50) String loginId,
        @Schema(example = "Pass1234!") @NotBlank @Size(max = 100) String password) {
}
