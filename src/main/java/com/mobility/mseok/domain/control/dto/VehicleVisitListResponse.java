package com.mobility.mseok.domain.control.dto;

import java.time.OffsetDateTime;
import java.util.List;

import com.mobility.mseok.global.response.PageInfo;

/**
 * 차량별 출입 및 방역 이력 응답(ADM-04).
 */
public record VehicleVisitListResponse(List<Item> items, PageInfo pageInfo) {

    public record Item(
            long entryId,
            OffsetDateTime enteredAt,
            String facilityName,
            String facilityType,
            String judgment,
            String judgmentReason,
            Long disinfectionId,
            String certificateNo) {
    }
}
