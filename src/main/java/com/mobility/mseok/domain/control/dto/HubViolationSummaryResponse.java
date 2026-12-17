package com.mobility.mseok.domain.control.dto;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 거점 방역 미이행 탐지 현황 및 추이 응답(HUB-16).
 */
public record HubViolationSummaryResponse(
        Kpi kpi,
        List<Map<String, Object>> facilityDevices,
        List<DailyTrendPoint> dailyTrend) {

    public record Kpi(
            long liveEnteringCount,
            long fulfilledCount,
            double fulfilledRate,
            long suspectedCount,
            double suspectedRate,
            long needsCheckCount,
            double needsCheckRate,
            String facilityStatus) {
    }

    public record DailyTrendPoint(
            LocalDate date,
            long count) {
    }
}
