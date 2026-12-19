package com.mobility.mseok.domain.control.dto;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * 전국 축산방역 종합현황 대시보드 응답(ADM-01).
 */
public record AdminDashboardResponse(
        Kpi kpi,
        FacilityOperationSummary facilityOperationSummary,
        List<AdminFacilityListResponse.MapMarker> facilityMapMarkers,
        GpsSummary gpsSummary,
        List<GpsTrendPoint> gpsTrend,
        ComplianceSummary complianceSummary,
        List<TrendPoint> statisticsTrend,
        List<RecentEntry> recentEntries,
        List<RecentAlert> recentAlerts) {

    public record Kpi(
            long registeredVehicleCount,
            long todayEntryCount,
            long todayEntryDiff,
            long todayCertificateCount,
            long todayCertificateDiff,
            double complianceRate,
            double complianceRateDiff,
            long suspectedViolationCount,
            long suspectedViolationDiff) {
    }

    public record FacilityOperationSummary(
            long totalCount,
            long normalCount,
            long inspectingCount,
            long stoppedCount) {
    }

    public record GpsSummary(
            long receivingCount,
            long noSignalCount,
            long drivingCount,
            long stoppedCount,
            long suspectedCount) {
    }

    public record GpsTrendPoint(OffsetDateTime measuredAt, long drivingCount) {
    }

    public record ComplianceSummary(
            long totalCount,
            long fulfilledCount,
            long unfulfilledCount,
            long needsCheckCount,
            double complianceRate) {
    }

    public record TrendPoint(
            LocalDate date,
            double value,
            long entryCount,
            long certificateCount,
            double complianceRate) {
    }

    public record RecentEntry(
            long entryId,
            OffsetDateTime enteredAt,
            String plateNumber,
            String vehicleType,
            String facilityName,
            String facilityType,
            String judgment) {
    }

    public record RecentAlert(
            long notificationId,
            String category,
            String severity,
            String title,
            String message,
            String targetType,
            Long targetId,
            OffsetDateTime createdAt) {
    }
}
