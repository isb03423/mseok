package com.mobility.mseok.domain.control.dto;

import java.util.List;

/**
 * 기간별·지역별 방역 통계 응답(ADM-14).
 */
public record AdminStatisticsResponse(
        Kpi kpi,
        List<PeriodStat> periodTrend,
        ComplianceBreakdown complianceBreakdown,
        List<RegionStat> regionStats,
        List<RatePoint> complianceRateTrend) {

    public record Kpi(
            long entryCount,
            long certificateCount,
            double complianceRate,
            long suspectedCount) {
    }

    public record PeriodStat(
            String period,
            long entryCount,
            long certificateCount,
            double complianceRate) {
    }

    public record ComplianceBreakdown(
            long fulfilledCount,
            long unfulfilledCount,
            long needsCheckCount,
            long totalCount) {
    }

    public record RegionStat(
            String region,
            long entryCount,
            long certificateCount,
            double complianceRate) {
    }

    public record RatePoint(
            String period,
            double complianceRate) {
    }
}
