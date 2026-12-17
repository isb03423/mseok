package com.mobility.mseok.domain.control.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 방역 미이행 조치 등록 및 검토 상태 변경 요청(COM-03).
 */
public record ViolationActionCreateRequest(
        @NotBlank(message = "검토 상태는 필수입니다.") String reviewStatus,
        String reviewResult,
        @NotBlank(message = "조치 유형은 필수입니다.") String actionType,
        @Size(max = 255, message = "조치 메모는 255자 이하여야 합니다.") String note) {
}
