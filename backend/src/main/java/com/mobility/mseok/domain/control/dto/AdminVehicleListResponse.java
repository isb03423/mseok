package com.mobility.mseok.domain.control.dto;

import java.time.OffsetDateTime;
import java.util.List;

import com.mobility.mseok.global.response.PageInfo;

/**
 * 등록 차량 목록 및 KPI 요약 응답(ADM-02).
 */
public record AdminVehicleListResponse(
        Summary summary,
        List<Item> items,
        PageInfo pageInfo,
        List<String> availableVehicleClasses) {

    public record Summary(
            long totalCount,
            long activeCount,
            double activeRate,
            long gpsEquippedCount,
            double gpsEquippedRate,
            long needsCheckCount,
            double needsCheckRate) {
    }

    public record Item(
            long vehicleId,
            String plateNumber,
            String vehicleClass,
            String vehicleType,
            String region,
            boolean gpsEquipped,
            String status,
            OffsetDateTime registeredAt) {
    }
}
