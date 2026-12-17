package com.mobility.mseok.domain.control.dto;

import java.time.OffsetDateTime;
import java.util.List;

import com.mobility.mseok.global.response.PageInfo;

/**
 * 방역 미이행 의심 목록 응답(COM-01).
 */
public record ViolationListResponse(List<Item> items, PageInfo pageInfo) {

    public record Item(
            long violationId,
            OffsetDateTime detectedAt,
            String plateNumber,
            String vehicleType,
            String violationType,
            String status,
            String reviewStatus,
            String processResult) {
    }
}
