package com.mobility.mseok.domain.control.dto;

import java.time.OffsetDateTime;

/**
 * 등록 차량 상세정보 및 최근 이력 응답(ADM-03).
 */
public record AdminVehicleDetailResponse(
        long vehicleId,
        String plateNumber,
        String status,
        String vehicleClass,
        String vehicleType,
        String region,
        OffsetDateTime registeredAt,
        boolean gpsEquipped,
        OffsetDateTime gpsLastReceivedAt,
        String ownerName,
        String maskedOwnerPhone,
        RecentEntry recentEntry,
        RecentDisinfection recentDisinfection) {

    public record RecentEntry(
            long entryId,
            OffsetDateTime enteredAt,
            long facilityId,
            String facilityName,
            String facilityType,
            String judgment,
            String judgmentReason) {
    }

    public record RecentDisinfection(
            long disinfectionId,
            OffsetDateTime completedAt,
            OffsetDateTime validUntil,
            long facilityId,
            String facilityName,
            String certificateNo) {
    }
}
