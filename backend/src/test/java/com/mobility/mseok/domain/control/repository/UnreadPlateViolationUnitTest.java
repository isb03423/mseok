package com.mobility.mseok.domain.control.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockingDetails;

import java.time.OffsetDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import com.mobility.mseok.domain.control.support.ControlSupport.TimeRange;

/** 번호판을 읽지 못한 도착이 미이행 조회에서 빠지지 않는지 SQL 조건만 확인한다. 집계 값은 통합 테스트에서 검증한다. */
class UnreadPlateViolationUnitTest {

    private static final OffsetDateTime START = OffsetDateTime.parse("2026-12-23T00:00:00+09:00");
    private static final OffsetDateTime END = START.plusDays(1);
    private static final String PLATE_REQUIRED = "pr.recognized_plate) IS NOT NULL";

    private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);

    @Test
    void violationQueriesDoNotRequirePlate() {
        TimeRange range = new TimeRange(START, END, true);
        ViolationRepository violations = new ViolationRepository(jdbc);
        AdminAnalyticsRepository analytics = new AdminAnalyticsRepository(jdbc);
        HubDashboardRepository hub = new HubDashboardRepository(jdbc);

        violations.countViolations(null, range, null, null, null);
        violations.findViolations(null, range, null, null, null, 0, 20);
        analytics.findViolationSummaryKpi(range, null, START, END);
        analytics.findViolationCountsByType(range, null);
        analytics.findEntryAggregate(START, END, null);
        hub.findEntryDayCounts(null, START, END);
        hub.findRecentViolations(null, 5);
        hub.findDailyViolationCounts(null, START, END);

        assertThat(executedSql()).hasSize(9).noneMatch(sql -> sql.contains(PLATE_REQUIRED));
    }

    @Test
    void entryCountersStillExcludeUnreadPlates() {
        new AdminAnalyticsRepository(jdbc).findEntryAggregate(START, END, null);
        new HubDashboardRepository(jdbc).findEntryDayCounts(null, START, END);

        // 차량번호가 NULL이면 COUNT(표현식)에서 제외된다. COUNT(*)는 미이행 의심 건수에만 사용한다.
        assertThat(executedSql()).hasSize(2).allSatisfy(sql -> assertThat(sql).containsOnlyOnce("COUNT(*)"));
    }

    private List<String> executedSql() {
        return mockingDetails(jdbc).getInvocations().stream().map(call -> call.<String>getArgument(0)).toList();
    }
}
