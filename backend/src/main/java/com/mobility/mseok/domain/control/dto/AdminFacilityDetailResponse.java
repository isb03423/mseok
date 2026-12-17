package com.mobility.mseok.domain.control.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 방역시설 상세 정보 응답(ADM-10).
 */
public record AdminFacilityDetailResponse(
        long facilityId,
        String facilityName,
        String facilityType,
        String facilitySubtype,
        String region,
        String address,
        BigDecimal latitude,
        BigDecimal longitude,
        String operationalStatus,
        boolean isHighRisk,
        LocalDate lastInspectedDate,
        long todayCount) {
}
