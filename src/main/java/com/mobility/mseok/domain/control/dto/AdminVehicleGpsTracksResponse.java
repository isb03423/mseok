package com.mobility.mseok.domain.control.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * 차량 이동 경로 및 방역 연계 이벤트 응답(ADM-08).
 */
public record AdminVehicleGpsTracksResponse(
        Summary summary,
        VehicleInfo vehicle,
        List<Coordinate> coordinates,
        List<RouteEvent> events) {

    public record Summary(
            double totalDistanceKm,
            long totalDurationMin,
            long visitedFacilityCount,
            String biosecurityStatus,
            String origin,
            String destination,
            int stopoverCount,
            String statusMessage) {
    }

    public record VehicleInfo(
            long vehicleId,
            String plateNumber,
            String vehicleType,
            String status,
            String region) {
    }

    public record Coordinate(
            BigDecimal latitude,
            BigDecimal longitude,
            OffsetDateTime recordedAt,
            BigDecimal speedKmh) {
    }

    public record RouteEvent(
            int seq,
            OffsetDateTime occurredAt,
            String eventType,
            String facilityName,
            String detail,
            boolean biosecurityLinked,
            BigDecimal latitude,
            BigDecimal longitude) {
    }
}
