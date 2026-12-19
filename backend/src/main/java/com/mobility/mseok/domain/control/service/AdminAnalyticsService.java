package com.mobility.mseok.domain.control.service;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mobility.mseok.domain.control.dto.AdminDashboardResponse;
import com.mobility.mseok.domain.control.dto.AdminFacilityListResponse;
import com.mobility.mseok.domain.control.dto.AdminStatisticsResponse;
import com.mobility.mseok.domain.control.dto.AdminViolationSummaryResponse;
import com.mobility.mseok.domain.control.repository.AdminAnalyticsRepository;
import com.mobility.mseok.domain.control.repository.AdminGpsRepository;
import com.mobility.mseok.domain.control.support.ControlClock;
import com.mobility.mseok.domain.control.support.ControlSupport;

import lombok.RequiredArgsConstructor;

/**
 * 통합관제 대시보드·방역 미이행 요약·방역 통계 서비스(ADM-01, ADM-13, ADM-14).
 */
@Service
@RequiredArgsConstructor
public class AdminAnalyticsService {

    private static final int RECENT_LIMIT = 10;
    private static final Set<String> STATS_PERIODS = Set.of("7D", "30D");
    private static final Set<String> STATS_METRICS = Set.of("ENTRIES", "CERTIFICATES", "COMPLIANCE_RATE");
    private static final Set<String> GRANULARITIES = Set.of("DAILY", "WEEKLY", "MONTHLY");
    private static final DateTimeFormatter MONTH_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM");
    private static final Map<String, String> VIOLATION_LABELS = buildViolationLabels();

    private final AdminAnalyticsRepository analyticsRepository;
    private final AdminGpsRepository gpsRepository;
    private final ControlClock clock;

    @Transactional(readOnly = true)
    public AdminDashboardResponse getAdminDashboard(String region, String statsPeriod, String statsMetric) {
        String trimmedRegion = ControlSupport.trimToNull(region);
        String resolvedPeriod = ControlSupport.validateOptionalEnum(statsPeriod, STATS_PERIODS, "statsPeriod");
        if (resolvedPeriod == null) {
            resolvedPeriod = "7D";
        }
        String resolvedMetric = ControlSupport.validateOptionalEnum(statsMetric, STATS_METRICS, "statsMetric");
        if (resolvedMetric == null) {
            resolvedMetric = "ENTRIES";
        }

        OffsetDateTime now = clock.now();
        LocalDate today = now.toLocalDate();
        OffsetDateTime todayStart = clock.startOfDay(today);
        OffsetDateTime tomorrowStart = clock.startOfDay(today.plusDays(1));
        OffsetDateTime yesterdayStart = clock.startOfDay(today.minusDays(1));

        long registeredVehicles = analyticsRepository.countActiveVehicles(trimmedRegion);
        AdminAnalyticsRepository.EntryAggregate todayEntries = analyticsRepository.findEntryAggregate(
                todayStart, tomorrowStart, trimmedRegion);
        AdminAnalyticsRepository.EntryAggregate yesterdayEntries = analyticsRepository.findEntryAggregate(
                yesterdayStart, todayStart, trimmedRegion);
        long todayCerts = analyticsRepository.countIssuedCertificates(todayStart, tomorrowStart, trimmedRegion);
        long yesterdayCerts = analyticsRepository.countIssuedCertificates(yesterdayStart, todayStart, trimmedRegion);

        double todayRate = ControlSupport.calculateRate(todayEntries.fulfilledCount(), todayEntries.totalCount());
        double yesterdayRate = ControlSupport.calculateRate(
                yesterdayEntries.fulfilledCount(), yesterdayEntries.totalCount());

        AdminDashboardResponse.Kpi kpi = new AdminDashboardResponse.Kpi(
                registeredVehicles,
                todayEntries.totalCount(),
                todayEntries.totalCount() - yesterdayEntries.totalCount(),
                todayCerts,
                todayCerts - yesterdayCerts,
                todayRate,
                ControlSupport.round1(todayRate - yesterdayRate),
                todayEntries.suspectedCount(),
                todayEntries.suspectedCount() - yesterdayEntries.suspectedCount());

        AdminDashboardResponse.FacilityOperationSummary facilitySummary = analyticsRepository
                .findFacilityOperationSummary(trimmedRegion);
        List<AdminFacilityListResponse.MapMarker> facilityMarkers = analyticsRepository
                .findDashboardFacilityMarkers(trimmedRegion, todayStart, tomorrowStart);

        AdminGpsRepository.RealtimeKpiCounts gpsCounts = gpsRepository.findRealtimeKpi(
                now.minusMinutes(AdminGpsService.NO_SIGNAL_THRESHOLD_MINUTES), trimmedRegion);
        AdminDashboardResponse.GpsSummary gpsSummary = new AdminDashboardResponse.GpsSummary(
                gpsCounts.receivingCount(),
                gpsCounts.noSignalCount(),
                gpsCounts.drivingCount(),
                gpsCounts.stoppedCount(),
                gpsCounts.suspectedCount());

        // 현재 관제 상태와 동일한 판정 기준으로 최근 6시간의 시간별 이동 차량 수를 재구성한다.
        List<AdminDashboardResponse.GpsTrendPoint> gpsTrend = new ArrayList<>();
        for (int hour = 6; hour > 0; hour--) {
            OffsetDateTime measuredAt = now.minusHours(hour);
            var counts = gpsRepository.findKpiAt(
                    measuredAt.minusMinutes(AdminGpsService.NO_SIGNAL_THRESHOLD_MINUTES), measuredAt, trimmedRegion);
            gpsTrend.add(new AdminDashboardResponse.GpsTrendPoint(measuredAt, counts.drivingCount()));
        }
        gpsTrend.add(new AdminDashboardResponse.GpsTrendPoint(now, gpsCounts.drivingCount()));

        AdminDashboardResponse.ComplianceSummary complianceSummary = new AdminDashboardResponse.ComplianceSummary(
                todayEntries.totalCount(),
                todayEntries.fulfilledCount(),
                todayEntries.unfulfilledCount(),
                todayEntries.needsCheckCount(),
                todayRate);

        int days = "30D".equals(resolvedPeriod) ? 30 : 7;
        LocalDate trendStart = today.minusDays(days - 1L);
        Map<LocalDate, AdminAnalyticsRepository.PeriodEntryCounts> dailyEntries = analyticsRepository
                .findDailyEntryCounts(clock.startOfDay(trendStart), tomorrowStart, trimmedRegion);
        Map<LocalDate, Long> dailyCerts = analyticsRepository
                .findDailyCertificateCounts(clock.startOfDay(trendStart), tomorrowStart, trimmedRegion);

        List<AdminDashboardResponse.TrendPoint> statisticsTrend = new ArrayList<>(days);
        for (int i = 0; i < days; i++) {
            LocalDate current = trendStart.plusDays(i);
            AdminAnalyticsRepository.PeriodEntryCounts ec = dailyEntries.getOrDefault(
                    current, new AdminAnalyticsRepository.PeriodEntryCounts(0L, 0L));
            long certCount = dailyCerts.getOrDefault(current, 0L);
            double rate = ControlSupport.calculateRate(ec.fulfilledCount(), ec.totalCount());
            double metricValue = switch (resolvedMetric) {
                case "CERTIFICATES" -> certCount;
                case "COMPLIANCE_RATE" -> rate;
                default -> ec.totalCount();
            };
            statisticsTrend.add(new AdminDashboardResponse.TrendPoint(
                    current, metricValue, ec.totalCount(), certCount, rate));
        }

        return new AdminDashboardResponse(
                kpi,
                facilitySummary,
                facilityMarkers,
                gpsSummary,
                gpsTrend,
                complianceSummary,
                statisticsTrend,
                analyticsRepository.findRecentEntries(trimmedRegion, RECENT_LIMIT),
                analyticsRepository.findRecentAlerts(trimmedRegion, RECENT_LIMIT));
    }

    @Transactional(readOnly = true)
    public AdminViolationSummaryResponse getViolationSummary(LocalDate fromDate, LocalDate toDate, String region) {
        ControlSupport.TimeRange timeRange = ControlSupport.parseDateRange(fromDate, toDate);
        String trimmedRegion = ControlSupport.trimToNull(region);

        LocalDate today = clock.today();
        AdminAnalyticsRepository.ViolationKpiCounts kpiCounts = analyticsRepository.findViolationSummaryKpi(
                timeRange, trimmedRegion, clock.startOfDay(today), clock.startOfDay(today.plusDays(1)));
        Map<String, Long> typeCounts = analyticsRepository.findViolationCountsByType(timeRange, trimmedRegion);

        List<AdminViolationSummaryResponse.TypeCount> byType = new ArrayList<>(VIOLATION_LABELS.size());
        for (Map.Entry<String, String> entry : VIOLATION_LABELS.entrySet()) {
            byType.add(new AdminViolationSummaryResponse.TypeCount(
                    entry.getKey(),
                    entry.getValue(),
                    typeCounts.getOrDefault(entry.getKey(), 0L)));
        }

        return new AdminViolationSummaryResponse(
                new AdminViolationSummaryResponse.Kpi(
                        kpiCounts.todayDetectedCount(),
                        kpiCounts.pendingCount(),
                        kpiCounts.inProgressCount(),
                        kpiCounts.completedCount()),
                byType);
    }

    @Transactional(readOnly = true)
    public AdminStatisticsResponse getBiosecurityStatistics(String granularity, LocalDate fromDate, LocalDate toDate,
            String region) {
        String resolvedGranularity = ControlSupport.validateOptionalEnum(granularity, GRANULARITIES, "granularity");
        if (resolvedGranularity == null) {
            resolvedGranularity = "DAILY";
        }
        LocalDate today = clock.today();
        LocalDate effectiveTo = toDate == null ? today : toDate;
        LocalDate effectiveFrom = fromDate != null ? fromDate : defaultFromDate(resolvedGranularity, effectiveTo);
        if (effectiveFrom.isAfter(effectiveTo)) {
            throw ControlSupport.invalidInput("조회 시작일은 종료일보다 이후일 수 없습니다.");
        }
        String trimmedRegion = ControlSupport.trimToNull(region);

        OffsetDateTime startAt = clock.startOfDay(effectiveFrom);
        OffsetDateTime endAt = clock.startOfDay(effectiveTo.plusDays(1));

        AdminAnalyticsRepository.EntryAggregate entryAgg = analyticsRepository.findEntryAggregate(
                startAt, endAt, trimmedRegion);
        long certCount = analyticsRepository.countIssuedCertificates(startAt, endAt, trimmedRegion);
        double overallRate = ControlSupport.calculateRate(entryAgg.fulfilledCount(), entryAgg.totalCount());

        String truncUnit = switch (resolvedGranularity) {
            case "WEEKLY" -> "week";
            case "MONTHLY" -> "month";
            default -> "day";
        };
        String dateFormat = "MONTHLY".equals(resolvedGranularity) ? "YYYY-MM" : "YYYY-MM-DD";

        Map<String, AdminAnalyticsRepository.PeriodEntryCounts> periodEntries = analyticsRepository
                .findEntryCountsByPeriod(truncUnit, dateFormat, startAt, endAt, trimmedRegion);
        Map<String, Long> periodCerts = analyticsRepository
                .findCertificateCountsByPeriod(truncUnit, dateFormat, startAt, endAt, trimmedRegion);

        List<String> keys = buildPeriodKeys(resolvedGranularity, effectiveFrom, effectiveTo);
        List<AdminStatisticsResponse.PeriodStat> periodTrend = new ArrayList<>(keys.size());
        List<AdminStatisticsResponse.RatePoint> rateTrend = new ArrayList<>(keys.size());
        for (String key : keys) {
            AdminAnalyticsRepository.PeriodEntryCounts ec = periodEntries.getOrDefault(
                    key, new AdminAnalyticsRepository.PeriodEntryCounts(0L, 0L));
            long certs = periodCerts.getOrDefault(key, 0L);
            double rate = ControlSupport.calculateRate(ec.fulfilledCount(), ec.totalCount());
            periodTrend.add(new AdminStatisticsResponse.PeriodStat(key, ec.totalCount(), certs, rate));
            rateTrend.add(new AdminStatisticsResponse.RatePoint(key, rate));
        }

        return new AdminStatisticsResponse(
                new AdminStatisticsResponse.Kpi(
                        entryAgg.totalCount(),
                        certCount,
                        overallRate,
                        entryAgg.suspectedCount()),
                periodTrend,
                new AdminStatisticsResponse.ComplianceBreakdown(
                        entryAgg.fulfilledCount(),
                        entryAgg.unfulfilledCount(),
                        entryAgg.needsCheckCount(),
                        entryAgg.totalCount()),
                analyticsRepository.findRegionStats(startAt, endAt, trimmedRegion),
                rateTrend);
    }

    private static LocalDate defaultFromDate(String granularity, LocalDate toDate) {
        return switch (granularity) {
            case "WEEKLY" -> toDate.minusWeeks(4);
            case "MONTHLY" -> toDate.minusMonths(5).withDayOfMonth(1);
            default -> toDate.minusDays(6);
        };
    }

    private static List<String> buildPeriodKeys(String granularity, LocalDate fromDate, LocalDate toDate) {
        List<String> keys = new ArrayList<>();
        switch (granularity) {
            case "WEEKLY" -> {
                LocalDate cursor = fromDate.with(DayOfWeek.MONDAY);
                LocalDate lastWeek = toDate.with(DayOfWeek.MONDAY);
                while (!cursor.isAfter(lastWeek)) {
                    keys.add(cursor.toString());
                    cursor = cursor.plusWeeks(1);
                }
            }
            case "MONTHLY" -> {
                YearMonth cursor = YearMonth.from(fromDate);
                YearMonth lastMonth = YearMonth.from(toDate);
                while (!cursor.isAfter(lastMonth)) {
                    keys.add(cursor.format(MONTH_FORMAT));
                    cursor = cursor.plusMonths(1);
                }
            }
            default -> {
                LocalDate cursor = fromDate;
                while (!cursor.isAfter(toDate)) {
                    keys.add(cursor.toString());
                    cursor = cursor.plusDays(1);
                }
            }
        }
        return keys;
    }

    private static Map<String, String> buildViolationLabels() {
        Map<String, String> map = new LinkedHashMap<>();
        map.put("NO_RECORD", "소독 이력 없음");
        map.put("EXPIRED", "소독 유효기간 만료");
        map.put("UNREGISTERED", "미등록 차량");
        map.put("NO_REDISINFECT_AFTER_RISK", "고위험시설 방문 후 재소독 미이행");
        map.put("RECOGNITION_FAIL", "번호판 인식 실패");
        return map;
    }
}
