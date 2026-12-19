package com.mobility.mseok.domain.control.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

import com.mobility.mseok.global.response.PageInfo;

/**
 * 실시간 GPS 관제 현황 및 차량 위치 목록 응답(ADM-06).
 */
public record AdminGpsRealtimeResponse(
        Kpi kpi,
        List<MapMarker> mapMarkers,
        List<Item> items,
        PageInfo pageInfo) {

    public record Kpi(
            long receivingCount,
            double receivingRate,
            long noSignalCount,
            double noSignalRate,
            long drivingCount,
            long stoppedCount,
            long suspectedCount,
            Object diffs) {
    }

    public record MapMarker(
            long vehicleId,
            String plateNumber,
            String status,
            BigDecimal latitude,
            BigDecimal longitude) {
    }

    public record Item(
            long vehicleId,
            String plateNumber,
            String vehicleType,
            String region,
            String status,
            BigDecimal latitude,
            BigDecimal longitude,
            BigDecimal currentSpeedKmh,
            OffsetDateTime lastReceivedAt,
            String routeFrom,
            String routeTo,
            OffsetDateTime startedAt) {
    }
}
