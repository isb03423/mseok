package com.mobility.mseok.domain.control.dto;

import java.util.List;

/**
 * 통합관제 방역 미이행 KPI 및 유형별 현황 응답(ADM-13).
 */
public record AdminViolationSummaryResponse(
        Kpi kpi,
        List<TypeCount> byType) {

    public record Kpi(
            long todayDetectedCount,
            long needsCheckCount,
            long inProgressCount,
            long completedCount) {
    }

    public record TypeCount(
            String violationType,
            String label,
            long count) {
    }
}
