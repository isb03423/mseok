package com.mobility.mseok.domain.control.dto;

import java.time.OffsetDateTime;
import java.util.List;

import com.mobility.mseok.global.response.PageInfo;

/**
 * 관할 차량 출입 이력 목록 및 KPI 응답(ADM-05).
 */
public record AdminVisitListResponse(
        Summary summary,
        List<Item> items,
        PageInfo pageInfo) {

    public record Summary(
            long todayCount,
            long todayDiff,
            long confirmedCount,
            long confirmedDiff,
            long unconfirmedCount,
            long unconfirmedDiff,
            long cumulativeCount) {
    }

    public record Item(
            long entryId,
            OffsetDateTime enteredAt,
            String plateNumber,
            String vehicleType,
            String facilityName,
            String facilityType,
            String disinfectionStatus,
            Long certificateId) {
    }
}
