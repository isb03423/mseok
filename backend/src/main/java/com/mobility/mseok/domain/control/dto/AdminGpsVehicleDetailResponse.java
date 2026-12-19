package com.mobility.mseok.domain.control.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * 선택 차량 실시간 GPS 상세 및 최근 속도 추이 응답(ADM-07).
 */
public record AdminGpsVehicleDetailResponse(
        long vehicleId,
        String plateNumber,
        String drivingStatus,
        OffsetDateTime lastReceivedAt,
        String vehicleType,
        String gpsStatus,
        String ownerRegion,
        BigDecimal currentSpeedKmh,
        BigDecimal latitude,
        BigDecimal longitude,
        AdminVehicleDetailResponse.RecentDisinfection latestDisinfection,
        AdminVehicleDetailResponse.RecentEntry latestEntry,
        String certificateNo,
        List<SpeedPoint> speedTrend,
        String routeFrom,
        String routeTo,
        OffsetDateTime startedAt) {

    public record SpeedPoint(
            OffsetDateTime recordedAt,
            BigDecimal speedKmh) {
    }
}
