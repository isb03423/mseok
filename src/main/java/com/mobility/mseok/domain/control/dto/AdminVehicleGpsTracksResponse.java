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
        List<RouteEvent> events,
        List<TripGps> trips) {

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

    /** gpsRecorded가 false이면 GPS 미수집 운행의 방문 시설 대체 좌표이다. */
    public record Coordinate(
            BigDecimal latitude,
            BigDecimal longitude,
            OffsetDateTime recordedAt,
            BigDecimal speedKmh,
            Long planId,
            boolean gpsRecorded) {
    }

    public record RouteEvent(
            int seq,
            OffsetDateTime occurredAt,
            String eventType,
            String facilityName,
            String detail,
            boolean biosecurityLinked,
            BigDecimal latitude,
            BigDecimal longitude,
            long entryId,
            long facilityId,
            Long planId,
            String eventCode,
            String violationType,
            String entryResult,
            Long disinfectionId) {
    }

    /**
     * 운행별 시작·종료 위치 정보. 거점에서 자동 시작된 경우에는 거점의 위치를 사용한다.
     * 그 외 시작 위치와 종료 위치는 최초·종료 직전 GPS 좌표를 사용한다.
     */
    public record TripGps(
            long planId,
            OffsetDateTime startedAt,
            BigDecimal startLatitude,
            BigDecimal startLongitude,
            String startFacilityName,
            OffsetDateTime endedAt,
            BigDecimal endLatitude,
            BigDecimal endLongitude) {
    }
}
