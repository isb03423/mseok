package com.mobility.mseok.domain.auth.dto;

import com.mobility.mseok.domain.auth.enums.SmsVerificationPurpose;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record SmsVerificationRequest(
        @NotNull SmsVerificationPurpose purpose,
        @Schema(example = "010-1234-5678") @NotBlank @Size(max = 20) String phone) {
}
