package com.mobility.mseok.domain.control.dto;

import java.time.OffsetDateTime;

/**
 * 관할 소독필증 상세 응답(ADM-12).
 */
public record AdminCertificateDetailResponse(
        long certificateId,
        String certificateNo,
        String plateNumber,
        String vehicleType,
        String maskedDriverName,
        String maskedDriverPhone,
        String facilityName,
        String region,
        String disinfectionZoneType,
        String regionName,
        String facilityAddress,
        OffsetDateTime disinfectedAt,
        OffsetDateTime validUntil,
        String disinfectionNote,
        String routeFrom,
        String routeTo,
        String status) {
}
