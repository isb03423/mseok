package com.mobility.mseok.domain.control.dto;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * 거점소독시설 종합현황 대시보드 응답(HUB-01).
 */
public record HubDashboardResponse(
        Kpi kpi,
        DailyProcessingBreakdown dailyProcessingBreakdown,
        List<HourlyPoint> hourlyTrend,
        Map<String, Long> equipmentSummary,
        List<RecentDisinfection> recentDisinfections,
        List<RecentViolation> recentViolations) {

    public record Kpi(
            long todayEntries,
            long entriesDiff,
            long todayCertificates,
            long certificatesDiff,
            double complianceRate,
            double complianceRateDiff,
            long suspectedCount,
            long suspectedDiff) {
    }

    public record DailyProcessingBreakdown(
            long fulfilledCount,
            long unfulfilledCount,
            long needsCheckCount,
            long totalCount) {
    }

    public record HourlyPoint(
            int hour,
            long entryCount,
            long certificateCount) {
    }

    public record RecentDisinfection(
            long disinfectionId,
            OffsetDateTime completedAt,
            String plateNumber,
            String vehicleType,
            String certificateNo,
            OffsetDateTime validUntil,
            String facilityName) {
    }

    public record RecentViolation(
            long violationId,
            OffsetDateTime detectedAt,
            String plateNumber,
            String vehicleType,
            String violationType,
            String status,
            String reviewStatus) {
    }
}
