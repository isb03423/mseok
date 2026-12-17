package com.mobility.mseok.domain.control.dto;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 방역 미이행 탐지 상세 및 조치 이력 응답(COM-02).
 */
public record ViolationDetailResponse(
        long violationId,
        String plateNumber,
        String status,
        String vehicleCategory,
        String vehicleType,
        boolean registered,
        OffsetDateTime latestDisinfectionAt,
        String certificateStatus,
        EntryRecord entryRecord,
        String detectedReason,
        List<ActionItem> actions) {

    public record EntryRecord(
            long entryId,
            long facilityId,
            String facilityName,
            String facilityType,
            OffsetDateTime enteredAt,
            String judgment,
            String judgmentReason,
            String gateCommand,
            String entryResult,
            String reviewStatus,
            String reviewResult,
            String reviewNote) {
    }

    public record ActionItem(
            long actionId,
            OffsetDateTime actedAt,
            String actionType,
            String note,
            String actorName) {
    }
}
