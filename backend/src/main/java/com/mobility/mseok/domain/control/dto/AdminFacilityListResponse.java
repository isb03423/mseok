package com.mobility.mseok.domain.control.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

import com.mobility.mseok.global.response.PageInfo;

/**
 * 방역시설(거점소독시설·통제초소) 현황·지도·목록 응답(ADM-09).
 */
public record AdminFacilityListResponse(
        Summary summary,
        List<MapMarker> mapMarkers,
        List<Item> items,
        PageInfo pageInfo,
        OffsetDateTime lastSyncedAt,
        List<String> catalogProvinces) {

    public record Summary(
            long totalCount,
            long normalCount,
            double normalRate,
            long inspectingCount,
            long stoppedCount,
            long todayProcessedCount) {
    }

    public record MapMarker(
            long facilityId,
            String facilityName,
            String facilityType,
            String region,
            BigDecimal latitude,
            BigDecimal longitude,
            String operationalStatus,
            long todayCount) {
    }

    public record Item(
            long facilityId,
            String facilityName,
            String region,
            String operationalStatus,
            long todayCount,
            LocalDate lastInspectedDate,
            String address,
            String operatingHours,
            String publicContactPhone) {
    }
}
