package com.mobility.mseok.domain.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record DriverIdentityVerifyRequest(
        @Schema(description = "AUTH-09에서 발급받은 본인인증 요청 ID") @NotBlank @Size(max = 36) String authRequestId,
        @Schema(description = "포트원 인증 ID(authRequestId와 같아야 함, 생략 가능)") @Size(max = 255) String identityVerificationId,
        @Schema(description = "로컬 모의 인증용 운전자 성명(선택)", example = "김민준") @Size(max = 50) String driverName,
        @Schema(description = "로컬 모의 인증용 휴대전화(선택)", example = "010-1234-5678") @Size(max = 20) String phone) {
}
