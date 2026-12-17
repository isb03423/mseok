package com.mobility.mseok.domain.control.dto;

import java.time.OffsetDateTime;

/**
 * 방역 미이행 조치 등록 응답(COM-03).
 */
public record ViolationActionResponse(
        long actionId,
        long violationId,
        String reviewStatus,
        String reviewResult,
        OffsetDateTime actedAt,
        String actorName) {
}
