package com.mobility.mseok.domain.control.service;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mobility.mseok.domain.control.dto.HubDashboardResponse;
import com.mobility.mseok.domain.control.dto.HubViolationSummaryResponse;
import com.mobility.mseok.domain.control.repository.HubDashboardRepository;
import com.mobility.mseok.domain.control.support.ControlClock;
import com.mobility.mseok.domain.control.support.ControlSupport;
import com.mobility.mseok.domain.equipment.service.EquipmentService;
import com.mobility.mseok.global.security.FacilityAccess;

import lombok.RequiredArgsConstructor;

/**
 * 거점소독시설 대시보드 및 방역 미이행 현황 서비스(HUB-01, HUB-16).
 */
@Service
@RequiredArgsConstructor
public class HubDashboardService {

    private static final int RECENT_LIMIT = 10;
    private static final int MAX_TREND_DAYS = 90;

    private final HubDashboardRepository hubRepository;
    private final ControlClock clock;
    private final EquipmentService equipment;

    @Transactional(readOnly = true)
    public HubDashboardResponse getHubDashboard(FacilityAccess.Scope scope, LocalDate date, Long requestedFacilityId) {
        Long effectiveFacilityId = scope.restrict(requestedFacilityId);
        LocalDate targetDate = date == null ? clock.today() : date;

        OffsetDateTime dayStart = clock.startOfDay(targetDate);
        OffsetDateTime dayEnd = clock.startOfDay(targetDate.plusDays(1));
        OffsetDateTime prevStart = clock.startOfDay(targetDate.minusDays(1));

        HubDashboardRepository.EntryDayCounts todayCounts = hubRepository.findEntryDayCounts(
                effectiveFacilityId, dayStart, dayEnd);
        HubDashboardRepository.EntryDayCounts prevCounts = hubRepository.findEntryDayCounts(
                effectiveFacilityId, prevStart, dayStart);
        long todayCerts = hubRepository.countIssuedCertificates(effectiveFacilityId, dayStart, dayEnd);
        long prevCerts = hubRepository.countIssuedCertificates(effectiveFacilityId, prevStart, dayStart);

        double todayRate = ControlSupport.calculateRate(todayCounts.fulfilledCount(), todayCounts.totalCount());
        double prevRate = ControlSupport.calculateRate(prevCounts.fulfilledCount(), prevCounts.totalCount());

        HubDashboardResponse.Kpi kpi = new HubDashboardResponse.Kpi(
                todayCounts.totalCount(),
                todayCounts.totalCount() - prevCounts.totalCount(),
                todayCerts,
                todayCerts - prevCerts,
                todayRate,
                ControlSupport.round1(todayRate - prevRate),
                todayCounts.suspectedCount(),
                todayCounts.suspectedCount() - prevCounts.suspectedCount());

        HubDashboardResponse.DailyProcessingBreakdown breakdown = new HubDashboardResponse.DailyProcessingBreakdown(
                todayCounts.fulfilledCount(),
                todayCounts.unfulfilledCount(),
                todayCounts.needsCheckCount(),
                todayCounts.totalCount());

        Map<Integer, Long> hourlyEntries = hubRepository.findHourlyEntries(effectiveFacilityId, dayStart, dayEnd);
        Map<Integer, Long> hourlyCerts = hubRepository.findHourlyCertificates(effectiveFacilityId, dayStart, dayEnd);
        List<HubDashboardResponse.HourlyPoint> hourlyTrend = new ArrayList<>(24);
        for (int hour = 0; hour < 24; hour++) {
            hourlyTrend.add(new HubDashboardResponse.HourlyPoint(
                    hour,
                    hourlyEntries.getOrDefault(hour, 0L),
                    hourlyCerts.getOrDefault(hour, 0L)));
        }

        return new HubDashboardResponse(
                kpi,
                breakdown,
                hourlyTrend,
                equipment.statusSummary(effectiveFacilityId),
                hubRepository.findRecentDisinfections(effectiveFacilityId, RECENT_LIMIT),
                hubRepository.findRecentViolations(effectiveFacilityId, RECENT_LIMIT));
    }

    @Transactional(readOnly = true)
    public HubViolationSummaryResponse getHubViolationSummary(
            FacilityAccess.Scope scope, Long requestedFacilityId, int days) {
        if (days < 1 || days > MAX_TREND_DAYS) {
            throw ControlSupport.invalidInput("조회 일수(days)는 1~90 사이여야 합니다.");
        }
        Long effectiveFacilityId = scope.restrict(requestedFacilityId);

        LocalDate today = clock.today();
        OffsetDateTime todayStart = clock.startOfDay(today);
        OffsetDateTime tomorrowStart = clock.startOfDay(today.plusDays(1));
        HubDashboardRepository.EntryDayCounts todayCounts = hubRepository.findEntryDayCounts(
                effectiveFacilityId, todayStart, tomorrowStart);

        String facilityStatus = null;
        if (effectiveFacilityId != null) {
            facilityStatus = hubRepository.findFacilityStatus(effectiveFacilityId)
                    .orElseThrow(() -> ControlSupport.notFound("시설을 찾을 수 없습니다."));
        }

        HubViolationSummaryResponse.Kpi kpi = new HubViolationSummaryResponse.Kpi(
                todayCounts.waitingCount(),
                todayCounts.fulfilledCount(),
                ControlSupport.calculateRate(todayCounts.fulfilledCount(), todayCounts.totalCount()),
                todayCounts.suspectedCount(),
                ControlSupport.calculateRate(todayCounts.suspectedCount(), todayCounts.totalCount()),
                todayCounts.needsCheckCount(),
                ControlSupport.calculateRate(todayCounts.needsCheckCount(), todayCounts.totalCount()),
                facilityStatus);

        LocalDate trendStartDate = today.minusDays(days - 1L);
        Map<LocalDate, Long> dailyCounts = hubRepository.findDailyViolationCounts(
                effectiveFacilityId, clock.startOfDay(trendStartDate), tomorrowStart);
        List<HubViolationSummaryResponse.DailyTrendPoint> trend = new ArrayList<>(days);
        for (int i = 0; i < days; i++) {
            LocalDate current = trendStartDate.plusDays(i);
            trend.add(new HubViolationSummaryResponse.DailyTrendPoint(
                    current, dailyCounts.getOrDefault(current, 0L)));
        }

        return new HubViolationSummaryResponse(kpi, equipment.equipmentRows(effectiveFacilityId), trend);
    }
}
