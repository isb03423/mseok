package com.mobility.mseok.domain.control.repository;

import java.sql.Types;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import com.mobility.mseok.domain.control.dto.AdminDashboardResponse;
import com.mobility.mseok.domain.control.dto.AdminFacilityListResponse;
import com.mobility.mseok.domain.control.dto.AdminStatisticsResponse;
import com.mobility.mseok.domain.control.support.ControlSupport;

import lombok.RequiredArgsConstructor;

/**
 * 통합관제 대시보드·위반 요약·방역 통계 조회 저장소(ADM-01, ADM-13, ADM-14).
 */
@Repository
@RequiredArgsConstructor
public class AdminAnalyticsRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public ViolationKpiCounts findViolationSummaryKpi(ControlSupport.TimeRange timeRange, String region,
            OffsetDateTime todayStart, OffsetDateTime tomorrowStart) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("todayStart", todayStart, Types.TIMESTAMP_WITH_TIMEZONE)
                .addValue("tomorrowStart", tomorrowStart, Types.TIMESTAMP_WITH_TIMEZONE);

        StringBuilder todaySql = new StringBuilder("""
                SELECT COUNT(*)
                FROM vehicle_entry ve
                """ + VisitRepository.RECOGNITION_JOIN + """
                JOIN facility f ON f.facility_id = ve.facility_id
                WHERE ve.violation_type IS NOT NULL
                  AND ve.violation_detected_at >= :todayStart
                  AND ve.violation_detected_at < :tomorrowStart
                """);
        if (region != null) {
            todaySql.append(" AND f.region ILIKE :regionPattern ESCAPE '\\'");
            params.addValue("regionPattern", "%" + ControlSupport.escapeLike(region) + "%");
        }
        Long todayDetected = jdbc.queryForObject(todaySql.toString(), params, Long.class);

        MapSqlParameterSource rangeParams = new MapSqlParameterSource();
        String where = buildViolationRangeWhere(rangeParams, timeRange, region);
        String sql = """
                SELECT COUNT(*) FILTER (WHERE ve.review_status = 'PENDING') AS pending_count,
                       COUNT(*) FILTER (WHERE ve.review_status = 'IN_PROGRESS') AS in_progress_count,
                       COUNT(*) FILTER (WHERE ve.review_status = 'DONE') AS completed_count
                FROM vehicle_entry ve
                """ + VisitRepository.RECOGNITION_JOIN + """
                JOIN facility f ON f.facility_id = ve.facility_id
                """ + where;

        return jdbc.queryForObject(sql, rangeParams, (rs, rowNum) -> new ViolationKpiCounts(
                todayDetected == null ? 0L : todayDetected,
                rs.getLong("pending_count"),
                rs.getLong("in_progress_count"),
                rs.getLong("completed_count")));
    }

    public Map<String, Long> findViolationCountsByType(ControlSupport.TimeRange timeRange, String region) {
        MapSqlParameterSource params = new MapSqlParameterSource();
        String where = buildViolationRangeWhere(params, timeRange, region);
        String sql = """
                SELECT ve.violation_type, COUNT(*) AS cnt
                FROM vehicle_entry ve
                """ + VisitRepository.RECOGNITION_JOIN + """
                JOIN facility f ON f.facility_id = ve.facility_id
                """ + where + " GROUP BY ve.violation_type";

        Map<String, Long> result = new HashMap<>();
        jdbc.query(sql, params, rs -> {
            result.put(rs.getString("violation_type"), rs.getLong("cnt"));
        });
        return result;
    }

    // 출입 건수는 차량번호가 있는 기록만 세고, 미이행 의심 건수는 번호판을 읽지 못한 도착도 포함한다.
    public EntryAggregate findEntryAggregate(OffsetDateTime start, OffsetDateTime end, String region) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("startAt", start, Types.TIMESTAMP_WITH_TIMEZONE)
                .addValue("endAt", end, Types.TIMESTAMP_WITH_TIMEZONE);
        StringBuilder sql = new StringBuilder("""
                SELECT COUNT(COALESCE(pr.corrected_plate, ve.plate_no, pr.recognized_plate))
                           FILTER (WHERE ve.attempted_at >= :startAt AND ve.attempted_at < :endAt) AS total_count,
                       COUNT(COALESCE(pr.corrected_plate, ve.plate_no, pr.recognized_plate))
                           FILTER (WHERE ve.attempted_at >= :startAt AND ve.attempted_at < :endAt
                           AND ve.judgment = 'FULFILLED') AS fulfilled_count,
                       COUNT(COALESCE(pr.corrected_plate, ve.plate_no, pr.recognized_plate))
                           FILTER (WHERE ve.attempted_at >= :startAt AND ve.attempted_at < :endAt
                           AND ve.judgment = 'UNFULFILLED') AS unfulfilled_count,
                       COUNT(COALESCE(pr.corrected_plate, ve.plate_no, pr.recognized_plate))
                           FILTER (WHERE ve.attempted_at >= :startAt AND ve.attempted_at < :endAt
                           AND ve.judgment = 'NEEDS_CHECK') AS needs_check_count,
                       COUNT(*) FILTER (WHERE ve.violation_detected_at >= :startAt
                           AND ve.violation_detected_at < :endAt) AS suspected_count
                FROM vehicle_entry ve
                """ + VisitRepository.RECOGNITION_JOIN + """
                JOIN facility f ON f.facility_id = ve.facility_id
                WHERE (ve.attempted_at >= :startAt AND ve.attempted_at < :endAt
                    OR ve.violation_detected_at >= :startAt AND ve.violation_detected_at < :endAt)
                """);
        if (region != null) {
            sql.append(" AND f.region ILIKE :regionPattern ESCAPE '\\'");
            params.addValue("regionPattern", "%" + ControlSupport.escapeLike(region) + "%");
        }
        return jdbc.queryForObject(sql.toString(), params, (rs, rowNum) -> new EntryAggregate(
                rs.getLong("total_count"),
                rs.getLong("fulfilled_count"),
                rs.getLong("unfulfilled_count"),
                rs.getLong("needs_check_count"),
                rs.getLong("suspected_count")));
    }

    public long countIssuedCertificates(OffsetDateTime start, OffsetDateTime end, String region) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("startAt", start, Types.TIMESTAMP_WITH_TIMEZONE)
                .addValue("endAt", end, Types.TIMESTAMP_WITH_TIMEZONE);
        StringBuilder sql = new StringBuilder("""
                SELECT COUNT(*)
                FROM disinfection d
                JOIN facility f ON f.facility_id = d.facility_id
                WHERE d.certificate_no IS NOT NULL
                  AND d.certificate_at >= :startAt
                  AND d.certificate_at < :endAt
                """);
        if (region != null) {
            sql.append(" AND f.region ILIKE :regionPattern ESCAPE '\\'");
            params.addValue("regionPattern", "%" + ControlSupport.escapeLike(region) + "%");
        }
        Long count = jdbc.queryForObject(sql.toString(), params, Long.class);
        return count == null ? 0L : count;
    }

    public Map<String, PeriodEntryCounts> findEntryCountsByPeriod(String truncUnit, String dateFormat,
            OffsetDateTime start, OffsetDateTime end, String region) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("startAt", start, Types.TIMESTAMP_WITH_TIMEZONE)
                .addValue("endAt", end, Types.TIMESTAMP_WITH_TIMEZONE);
        StringBuilder sql = new StringBuilder("SELECT to_char(date_trunc('" + truncUnit
                + "', ve.attempted_at AT TIME ZONE 'Asia/Seoul'), '" + dateFormat + "') AS period_key, "
                + "COUNT(*) AS total_count, "
                + "COUNT(*) FILTER (WHERE ve.judgment = 'FULFILLED') AS fulfilled_count "
                + "FROM vehicle_entry ve "
                + VisitRepository.RECOGNIZED_PLATE_JOIN
                + "JOIN facility f ON f.facility_id = ve.facility_id "
                + "WHERE ve.attempted_at >= :startAt AND ve.attempted_at < :endAt ");
        if (region != null) {
            sql.append("AND f.region ILIKE :regionPattern ESCAPE '\\' ");
            params.addValue("regionPattern", "%" + ControlSupport.escapeLike(region) + "%");
        }
        sql.append("GROUP BY period_key ORDER BY period_key ASC");

        Map<String, PeriodEntryCounts> result = new LinkedHashMap<>();
        jdbc.query(sql.toString(), params, rs -> {
            result.put(rs.getString("period_key"), new PeriodEntryCounts(
                    rs.getLong("total_count"),
                    rs.getLong("fulfilled_count")));
        });
        return result;
    }

    public Map<String, Long> findCertificateCountsByPeriod(String truncUnit, String dateFormat,
            OffsetDateTime start, OffsetDateTime end, String region) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("startAt", start, Types.TIMESTAMP_WITH_TIMEZONE)
                .addValue("endAt", end, Types.TIMESTAMP_WITH_TIMEZONE);
        StringBuilder sql = new StringBuilder("SELECT to_char(date_trunc('" + truncUnit
                + "', d.certificate_at AT TIME ZONE 'Asia/Seoul'), '" + dateFormat + "') AS period_key, "
                + "COUNT(*) AS cert_count "
                + "FROM disinfection d "
                + "JOIN facility f ON f.facility_id = d.facility_id "
                + "WHERE d.certificate_no IS NOT NULL "
                + "AND d.certificate_at >= :startAt AND d.certificate_at < :endAt ");
        if (region != null) {
            sql.append("AND f.region ILIKE :regionPattern ESCAPE '\\' ");
            params.addValue("regionPattern", "%" + ControlSupport.escapeLike(region) + "%");
        }
        sql.append("GROUP BY period_key ORDER BY period_key ASC");

        Map<String, Long> result = new LinkedHashMap<>();
        jdbc.query(sql.toString(), params, rs -> {
            result.put(rs.getString("period_key"), rs.getLong("cert_count"));
        });
        return result;
    }

    public List<AdminStatisticsResponse.RegionStat> findRegionStats(OffsetDateTime start, OffsetDateTime end,
            String region) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("startAt", start, Types.TIMESTAMP_WITH_TIMEZONE)
                .addValue("endAt", end, Types.TIMESTAMP_WITH_TIMEZONE);
        String regionFilter = "";
        if (region != null) {
            regionFilter = " AND f.region ILIKE :regionPattern ESCAPE '\\'";
            params.addValue("regionPattern", "%" + ControlSupport.escapeLike(region) + "%");
        }

        String sql = """
                WITH entry_by_region AS (
                    SELECT COALESCE(f.region, '미지정') AS region_name,
                           COUNT(*) AS entry_count,
                           COUNT(*) FILTER (WHERE ve.judgment = 'FULFILLED') AS fulfilled_count
                    FROM vehicle_entry ve
                """ + VisitRepository.RECOGNIZED_PLATE_JOIN + """
                    JOIN facility f ON f.facility_id = ve.facility_id
                    WHERE ve.attempted_at >= :startAt
                      AND ve.attempted_at < :endAt
                """ + regionFilter + """
                    GROUP BY COALESCE(f.region, '미지정')
                ),
                cert_by_region AS (
                    SELECT COALESCE(f.region, '미지정') AS region_name,
                           COUNT(*) AS cert_count
                    FROM disinfection d
                    JOIN facility f ON f.facility_id = d.facility_id
                    WHERE d.certificate_no IS NOT NULL
                      AND d.certificate_at >= :startAt
                      AND d.certificate_at < :endAt
                """ + regionFilter + """
                    GROUP BY COALESCE(f.region, '미지정')
                )
                SELECT COALESCE(e.region_name, c.region_name) AS region_name,
                       COALESCE(e.entry_count, 0) AS entry_count,
                       COALESCE(e.fulfilled_count, 0) AS fulfilled_count,
                       COALESCE(c.cert_count, 0) AS cert_count
                FROM entry_by_region e
                FULL OUTER JOIN cert_by_region c ON c.region_name = e.region_name
                ORDER BY entry_count DESC, region_name ASC
                """;

        return jdbc.query(sql, params, (rs, rowNum) -> {
            long entryCount = rs.getLong("entry_count");
            long fulfilledCount = rs.getLong("fulfilled_count");
            return new AdminStatisticsResponse.RegionStat(
                    rs.getString("region_name"),
                    entryCount,
                    rs.getLong("cert_count"),
                    ControlSupport.calculateRate(fulfilledCount, entryCount));
        });
    }

    public long countActiveVehicles(String region) {
        MapSqlParameterSource params = new MapSqlParameterSource();
        StringBuilder sql = new StringBuilder("""
                SELECT COUNT(*)
                FROM vehicle v
                LEFT JOIN facility f ON f.facility_id = v.home_facility_id
                WHERE v.status = 'ACTIVE'
                """);
        if (region != null) {
            sql.append(" AND f.region ILIKE :regionPattern ESCAPE '\\'");
            params.addValue("regionPattern", "%" + ControlSupport.escapeLike(region) + "%");
        }
        Long count = jdbc.queryForObject(sql.toString(), params, Long.class);
        return count == null ? 0L : count;
    }

    public AdminDashboardResponse.FacilityOperationSummary findFacilityOperationSummary(String region) {
        MapSqlParameterSource params = new MapSqlParameterSource();
        StringBuilder sql = new StringBuilder("""
                SELECT COUNT(*) AS total_count,
                       COUNT(*) FILTER (WHERE f.mafra_key IS NULL AND f.is_active
                                            AND NOT f.inspection_in_progress) AS normal_count,
                       COUNT(*) FILTER (WHERE f.mafra_key IS NULL AND f.is_active
                                            AND f.inspection_in_progress) AS inspecting_count,
                       COUNT(*) FILTER (WHERE f.mafra_key IS NULL AND NOT f.is_active) AS stopped_count
                FROM facility f
                WHERE f.catalog_visible
                """);
        if (region != null) {
            sql.append(" AND f.region ILIKE :regionPattern ESCAPE '\\'");
            params.addValue("regionPattern", "%" + ControlSupport.escapeLike(region) + "%");
        }
        return jdbc.queryForObject(sql.toString(), params,
                (rs, rowNum) -> new AdminDashboardResponse.FacilityOperationSummary(
                        rs.getLong("total_count"),
                        rs.getLong("normal_count"),
                        rs.getLong("inspecting_count"),
                        rs.getLong("stopped_count")));
    }

    public List<AdminFacilityListResponse.MapMarker> findDashboardFacilityMarkers(String region,
            OffsetDateTime todayStart, OffsetDateTime tomorrowStart) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("todayStart", todayStart, Types.TIMESTAMP_WITH_TIMEZONE)
                .addValue("tomorrowStart", tomorrowStart, Types.TIMESTAMP_WITH_TIMEZONE);
        StringBuilder sql = new StringBuilder("""
                SELECT f.facility_id,
                       f.facility_name,
                       f.facility_type,
                       f.region,
                       f.latitude,
                       f.longitude,
                """ + AdminFacilityRepository.FACILITY_STATUS + """
                        AS operational_status,
                """ + AdminFacilityRepository.TODAY_COUNT_EXPR + """
                       AS today_count
                FROM facility f
                WHERE f.catalog_visible
                """);
        if (region != null) {
            sql.append(" AND f.region ILIKE :regionPattern ESCAPE '\\'");
            params.addValue("regionPattern", "%" + ControlSupport.escapeLike(region) + "%");
        }
        sql.append(" ORDER BY f.facility_name ASC, f.facility_id ASC");

        return jdbc.query(sql.toString(), params, (rs, rowNum) -> new AdminFacilityListResponse.MapMarker(
                rs.getLong("facility_id"),
                rs.getString("facility_name"),
                rs.getString("facility_type"),
                rs.getString("region"),
                ControlSupport.getNullableBigDecimal(rs, "latitude"),
                ControlSupport.getNullableBigDecimal(rs, "longitude"),
                rs.getString("operational_status"),
                rs.getLong("today_count")));
    }

    public Map<LocalDate, PeriodEntryCounts> findDailyEntryCounts(OffsetDateTime start, OffsetDateTime end,
            String region) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("startAt", start, Types.TIMESTAMP_WITH_TIMEZONE)
                .addValue("endAt", end, Types.TIMESTAMP_WITH_TIMEZONE);
        StringBuilder sql = new StringBuilder("""
                SELECT (ve.attempted_at AT TIME ZONE 'Asia/Seoul')::DATE AS day_date,
                       COUNT(*) AS total_count,
                       COUNT(*) FILTER (WHERE ve.judgment = 'FULFILLED') AS fulfilled_count
                FROM vehicle_entry ve
                """ + VisitRepository.RECOGNIZED_PLATE_JOIN + """
                JOIN facility f ON f.facility_id = ve.facility_id
                WHERE ve.attempted_at >= :startAt
                  AND ve.attempted_at < :endAt
                """);
        if (region != null) {
            sql.append(" AND f.region ILIKE :regionPattern ESCAPE '\\'");
            params.addValue("regionPattern", "%" + ControlSupport.escapeLike(region) + "%");
        }
        sql.append(" GROUP BY day_date");

        Map<LocalDate, PeriodEntryCounts> result = new HashMap<>();
        jdbc.query(sql.toString(), params, rs -> {
            result.put(rs.getObject("day_date", LocalDate.class), new PeriodEntryCounts(
                    rs.getLong("total_count"),
                    rs.getLong("fulfilled_count")));
        });
        return result;
    }

    public Map<LocalDate, Long> findDailyCertificateCounts(OffsetDateTime start, OffsetDateTime end, String region) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("startAt", start, Types.TIMESTAMP_WITH_TIMEZONE)
                .addValue("endAt", end, Types.TIMESTAMP_WITH_TIMEZONE);
        StringBuilder sql = new StringBuilder("""
                SELECT (d.certificate_at AT TIME ZONE 'Asia/Seoul')::DATE AS day_date,
                       COUNT(*) AS cert_count
                FROM disinfection d
                JOIN facility f ON f.facility_id = d.facility_id
                WHERE d.certificate_no IS NOT NULL
                  AND d.certificate_at >= :startAt
                  AND d.certificate_at < :endAt
                """);
        if (region != null) {
            sql.append(" AND f.region ILIKE :regionPattern ESCAPE '\\'");
            params.addValue("regionPattern", "%" + ControlSupport.escapeLike(region) + "%");
        }
        sql.append(" GROUP BY day_date");

        Map<LocalDate, Long> result = new HashMap<>();
        jdbc.query(sql.toString(), params, rs -> {
            result.put(rs.getObject("day_date", LocalDate.class), rs.getLong("cert_count"));
        });
        return result;
    }

    public List<AdminDashboardResponse.RecentEntry> findRecentEntries(String region, int limit) {
        MapSqlParameterSource params = new MapSqlParameterSource("limit", limit);
        StringBuilder sql = new StringBuilder("""
                SELECT ve.entry_id,
                       ve.attempted_at,
                       COALESCE(pr.corrected_plate, ve.plate_no, pr.recognized_plate) AS plate_no,
                       COALESCE(v.vehicle_type, di.vehicle_type) AS vehicle_type,
                       f.facility_name,
                       f.facility_type,
                       ve.judgment
                FROM vehicle_entry ve
                """ + VisitRepository.RECOGNIZED_PLATE_JOIN + """
                JOIN facility f ON f.facility_id = ve.facility_id
                LEFT JOIN vehicle v ON v.vehicle_id = ve.vehicle_id
                LEFT JOIN disinfection di ON di.entry_id = ve.entry_id
                WHERE 1 = 1
                """);
        if (region != null) {
            sql.append(" AND f.region ILIKE :regionPattern ESCAPE '\\'");
            params.addValue("regionPattern", "%" + ControlSupport.escapeLike(region) + "%");
        }
        sql.append(" ORDER BY ve.attempted_at DESC, ve.entry_id DESC LIMIT :limit");

        return jdbc.query(sql.toString(), params, (rs, rowNum) -> new AdminDashboardResponse.RecentEntry(
                rs.getLong("entry_id"),
                ControlSupport.toKst(rs, "attempted_at"),
                rs.getString("plate_no"),
                rs.getString("vehicle_type"),
                rs.getString("facility_name"),
                rs.getString("facility_type"),
                rs.getString("judgment")));
    }

    public List<AdminDashboardResponse.RecentAlert> findRecentAlerts(String region, int limit) {
        MapSqlParameterSource params = new MapSqlParameterSource("limit", limit);
        StringBuilder sql = new StringBuilder("""
                SELECT n.notification_id,
                       n.category,
                       n.severity,
                       n.title,
                       n.message,
                       n.target_type,
                       n.target_id,
                       n.created_at
                FROM notification n
                LEFT JOIN facility f ON f.facility_id = n.facility_id
                WHERE n.audience IN ('ALL', 'CONTROL')
                """);
        if (region != null) {
            sql.append(" AND (n.facility_id IS NULL OR f.region ILIKE :regionPattern ESCAPE '\\')");
            params.addValue("regionPattern", "%" + ControlSupport.escapeLike(region) + "%");
        }
        sql.append(" ORDER BY n.created_at DESC, n.notification_id DESC LIMIT :limit");

        return jdbc.query(sql.toString(), params, (rs, rowNum) -> new AdminDashboardResponse.RecentAlert(
                rs.getLong("notification_id"),
                rs.getString("category"),
                rs.getString("severity"),
                rs.getString("title"),
                rs.getString("message"),
                rs.getString("target_type"),
                ControlSupport.getNullableLong(rs, "target_id"),
                ControlSupport.toKst(rs, "created_at")));
    }

    private String buildViolationRangeWhere(MapSqlParameterSource params, ControlSupport.TimeRange timeRange,
            String region) {
        StringBuilder where = new StringBuilder(
                "WHERE ve.violation_type IS NOT NULL");
        if (timeRange.start() != null) {
            where.append(" AND ve.violation_detected_at >= :fromAt");
            params.addValue("fromAt", timeRange.start(), Types.TIMESTAMP_WITH_TIMEZONE);
        }
        if (timeRange.end() != null) {
            where.append(timeRange.endExclusive()
                    ? " AND ve.violation_detected_at < :toAt"
                    : " AND ve.violation_detected_at <= :toAt");
            params.addValue("toAt", timeRange.end(), Types.TIMESTAMP_WITH_TIMEZONE);
        }
        if (region != null) {
            where.append(" AND f.region ILIKE :regionPattern ESCAPE '\\'");
            params.addValue("regionPattern", "%" + ControlSupport.escapeLike(region) + "%");
        }
        return where.toString();
    }

    public record ViolationKpiCounts(
            long todayDetectedCount,
            long pendingCount,
            long inProgressCount,
            long completedCount) {
    }

    public record EntryAggregate(
            long totalCount,
            long fulfilledCount,
            long unfulfilledCount,
            long needsCheckCount,
            long suspectedCount) {
    }

    public record PeriodEntryCounts(
            long totalCount,
            long fulfilledCount) {
    }
}
