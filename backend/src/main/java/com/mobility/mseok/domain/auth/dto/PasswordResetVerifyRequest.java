package com.mobility.mseok.domain.auth.dto;

import com.mobility.mseok.global.security.UserRole;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record PasswordResetVerifyRequest(
        @Schema(example = "HUB_ADMIN") @NotNull UserRole role,
        @Schema(example = "홍성 거점소독시설") @NotBlank @Size(max = 100) String organizationName,
        @Schema(example = "김관리") @NotBlank @Size(max = 50) String userName,
        @Schema(example = "hubadmin01") @NotBlank @Size(max = 50) String loginId,
        @Schema(example = "010-1234-5678") @NotBlank @Size(max = 20) String phone,
        @NotBlank @Size(max = 36) String verificationId,
        @Schema(example = "123456") @NotBlank @Pattern(regexp = "^\\d{6}$") String verificationCode) {
}
