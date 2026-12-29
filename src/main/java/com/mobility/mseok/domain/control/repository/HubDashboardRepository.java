package com.mobility.mseok.domain.control.repository;

import java.sql.Types;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import com.mobility.mseok.domain.control.dto.HubDashboardResponse;
import com.mobility.mseok.domain.control.support.ControlSupport;

import lombok.RequiredArgsConstructor;

/**
 * 거점소독시설 대시보드 및 방역 미이행 현황 조회 저장소(HUB-01, HUB-16).
 */
@Repository
@RequiredArgsConstructor
public class HubDashboardRepository {

    private final NamedParameterJdbcTemplate jdbc;

    // 출입은 번호판이 확인된 기록을, 의심 건수는 탐지 시각이 있는 기록을 집계한다.
    public EntryDayCounts findEntryDayCounts(Long facilityId, OffsetDateTime start, OffsetDateTime end) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("startAt", start, Types.TIMESTAMP_WITH_TIMEZONE)
                .addValue("endAt", end, Types.TIMESTAMP_WITH_TIMEZONE);
        StringBuilder sql = new StringBuilder("""
                SELECT COUNT(COALESCE(pr.corrected_plate, ve.plate_no, pr.recognized_plate))
                           FILTER (WHERE ve.attempted_at >= :startAt AND ve.attempted_at < :endAt) AS total_count,
                       COUNT(COALESCE(pr.corrected_plate, ve.plate_no, pr.recognized_plate))
                           FILTER (WHERE ve.attempted_at >= :startAt AND ve.attempted_at < :endAt
                           AND processing.judgment = 'FULFILLED') AS fulfilled_count,
                       COUNT(COALESCE(pr.corrected_plate, ve.plate_no, pr.recognized_plate))
                           FILTER (WHERE ve.attempted_at >= :startAt AND ve.attempted_at < :endAt
                           AND processing.judgment = 'UNFULFILLED') AS unfulfilled_count,
                       COUNT(COALESCE(pr.corrected_plate, ve.plate_no, pr.recognized_plate))
                           FILTER (WHERE ve.attempted_at >= :startAt AND ve.attempted_at < :endAt
                           AND processing.judgment = 'NEEDS_CHECK') AS needs_check_count,
                       COUNT(*) FILTER (WHERE ve.violation_detected_at >= :startAt
                           AND ve.violation_detected_at < :endAt) AS suspected_count,
                       COUNT(COALESCE(pr.corrected_plate, ve.plate_no, pr.recognized_plate))
                           FILTER (WHERE ve.attempted_at >= :startAt AND ve.attempted_at < :endAt
                           AND ve.entry_result = 'WAITING') AS waiting_count
                FROM vehicle_entry ve
                """ + VisitRepository.RECOGNITION_JOIN + VisitRepository.PROCESSING_JOIN + """
                WHERE (ve.attempted_at >= :startAt AND ve.attempted_at < :endAt
                    OR ve.violation_detected_at >= :startAt AND ve.violation_detected_at < :endAt)
                """);
        if (facilityId != null) {
            sql.append(" AND ve.facility_id = :facilityId");
            params.addValue("facilityId", facilityId);
        }
        return jdbc.queryForObject(sql.toString(), params, (rs, rowNum) -> new EntryDayCounts(
                rs.getLong("total_count"),
                rs.getLong("fulfilled_count"),
                rs.getLong("unfulfilled_count"),
                rs.getLong("needs_check_count"),
                rs.getLong("suspected_count"),
                rs.getLong("waiting_count")));
    }

    public long countIssuedCertificates(Long facilityId, OffsetDateTime start, OffsetDateTime end) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("startAt", start, Types.TIMESTAMP_WITH_TIMEZONE)
                .addValue("endAt", end, Types.TIMESTAMP_WITH_TIMEZONE);
        StringBuilder sql = new StringBuilder("""
                SELECT COUNT(*)
                FROM disinfection d
                WHERE d.certificate_no IS NOT NULL
                  AND d.certificate_at >= :startAt
                  AND d.certificate_at < :endAt
                """);
        if (facilityId != null) {
            sql.append(" AND d.facility_id = :facilityId");
            params.addValue("facilityId", facilityId);
        }
        Long count = jdbc.queryForObject(sql.toString(), params, Long.class);
        return count == null ? 0L : count;
    }

    public Map<Integer, Long> findHourlyEntries(Long facilityId, OffsetDateTime start, OffsetDateTime end) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("startAt", start, Types.TIMESTAMP_WITH_TIMEZONE)
                .addValue("endAt", end, Types.TIMESTAMP_WITH_TIMEZONE);
        StringBuilder sql = new StringBuilder("""
                SELECT EXTRACT(HOUR FROM ve.attempted_at AT TIME ZONE 'Asia/Seoul')::INT AS hour_of_day,
                       COUNT(*) AS cnt
                FROM vehicle_entry ve
                """ + VisitRepository.RECOGNIZED_PLATE_JOIN + """
                WHERE ve.attempted_at >= :startAt
                  AND ve.attempted_at < :endAt
                """);
        if (facilityId != null) {
            sql.append(" AND ve.facility_id = :facilityId");
            params.addValue("facilityId", facilityId);
        }
        sql.append(" GROUP BY hour_of_day");

        Map<Integer, Long> result = new HashMap<>();
        jdbc.query(sql.toString(), params, rs -> {
            result.put(rs.getInt("hour_of_day"), rs.getLong("cnt"));
        });
        return result;
    }

    public Map<Integer, Long> findHourlyCertificates(Long facilityId, OffsetDateTime start, OffsetDateTime end) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("startAt", start, Types.TIMESTAMP_WITH_TIMEZONE)
                .addValue("endAt", end, Types.TIMESTAMP_WITH_TIMEZONE);
        StringBuilder sql = new StringBuilder("""
                SELECT EXTRACT(HOUR FROM d.certificate_at AT TIME ZONE 'Asia/Seoul')::INT AS hour_of_day,
                       COUNT(*) AS cnt
                FROM disinfection d
                WHERE d.certificate_no IS NOT NULL
                  AND d.certificate_at >= :startAt
                  AND d.certificate_at < :endAt
                """);
        if (facilityId != null) {
            sql.append(" AND d.facility_id = :facilityId");
            params.addValue("facilityId", facilityId);
        }
        sql.append(" GROUP BY hour_of_day");

        Map<Integer, Long> result = new HashMap<>();
        jdbc.query(sql.toString(), params, rs -> {
            result.put(rs.getInt("hour_of_day"), rs.getLong("cnt"));
        });
        return result;
    }

    public List<HubDashboardResponse.RecentDisinfection> findRecentDisinfections(Long facilityId, int limit) {
        MapSqlParameterSource params = new MapSqlParameterSource("limit", limit);
        StringBuilder sql = new StringBuilder("""
                SELECT d.disinfection_id,
                       d.completed_at,
                       d.plate_no,
                       COALESCE(v.vehicle_type, d.vehicle_type) AS vehicle_type,
                       d.certificate_no,
                       d.valid_until,
                       f.facility_name
                FROM disinfection d
                JOIN facility f ON f.facility_id = d.facility_id
                LEFT JOIN vehicle v ON v.vehicle_id = d.vehicle_id
                WHERE 1 = 1
                """);
        if (facilityId != null) {
            sql.append(" AND d.facility_id = :facilityId");
            params.addValue("facilityId", facilityId);
        }
        sql.append(" ORDER BY d.completed_at DESC, d.disinfection_id DESC LIMIT :limit");

        return jdbc.query(sql.toString(), params, (rs, rowNum) -> new HubDashboardResponse.RecentDisinfection(
                rs.getLong("disinfection_id"),
                ControlSupport.toKst(rs, "completed_at"),
                rs.getString("plate_no"),
                rs.getString("vehicle_type"),
                rs.getString("certificate_no"),
                ControlSupport.toKst(rs, "valid_until"),
                rs.getString("facility_name")));
    }

    public List<HubDashboardResponse.RecentViolation> findRecentViolations(Long facilityId, int limit) {
        MapSqlParameterSource params = new MapSqlParameterSource("limit", limit);
        StringBuilder sql = new StringBuilder("""
                SELECT ve.entry_id,
                       ve.violation_detected_at,
                       COALESCE(pr.corrected_plate, ve.plate_no, pr.recognized_plate) AS plate_no,
                       COALESCE(v.vehicle_type, di.vehicle_type) AS vehicle_type,
                       ve.violation_type,
                       CASE WHEN ve.violation_type = 'NO_RECORD' THEN 'UNFULFILLED' ELSE 'NEEDS_CHECK' END AS judgment,
                       ve.review_status
                FROM vehicle_entry ve
                """ + VisitRepository.RECOGNITION_JOIN + """
                LEFT JOIN vehicle v ON v.vehicle_id = ve.vehicle_id
                LEFT JOIN disinfection di ON di.entry_id = ve.entry_id
                WHERE ve.violation_type IS NOT NULL
                """);
        if (facilityId != null) {
            sql.append(" AND ve.facility_id = :facilityId");
            params.addValue("facilityId", facilityId);
        }
        sql.append(" ORDER BY ve.violation_detected_at DESC, ve.entry_id DESC LIMIT :limit");

        return jdbc.query(sql.toString(), params, (rs, rowNum) -> new HubDashboardResponse.RecentViolation(
                rs.getLong("entry_id"),
                ControlSupport.toKst(rs, "violation_detected_at"),
                rs.getString("plate_no"),
                rs.getString("vehicle_type"),
                rs.getString("violation_type"),
                rs.getString("judgment"),
                rs.getString("review_status")));
    }

    public Optional<String> findFacilityStatus(long facilityId) {
        String sql = """
                SELECT CASE WHEN NOT is_active THEN 'STOPPED'
                            WHEN inspection_in_progress THEN 'INSPECTING' ELSE 'NORMAL' END
                FROM facility WHERE facility_id = :facilityId
                """;
        List<String> rows = jdbc.query(
                sql,
                new MapSqlParameterSource("facilityId", facilityId),
                (rs, rowNum) -> rs.getString(1));
        return rows.stream().findFirst();
    }

    public Map<LocalDate, Long> findDailyViolationCounts(Long facilityId, OffsetDateTime start, OffsetDateTime end) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("startAt", start, Types.TIMESTAMP_WITH_TIMEZONE)
                .addValue("endAt", end, Types.TIMESTAMP_WITH_TIMEZONE);
        StringBuilder sql = new StringBuilder("""
                SELECT (ve.violation_detected_at AT TIME ZONE 'Asia/Seoul')::DATE AS day_date,
                       COUNT(*) AS cnt
                FROM vehicle_entry ve
                """ + VisitRepository.RECOGNITION_JOIN + """
                WHERE ve.violation_type IS NOT NULL
                  AND ve.violation_detected_at >= :startAt
                  AND ve.violation_detected_at < :endAt
                """);
        if (facilityId != null) {
            sql.append(" AND ve.facility_id = :facilityId");
            params.addValue("facilityId", facilityId);
        }
        sql.append(" GROUP BY day_date");

        Map<LocalDate, Long> result = new HashMap<>();
        jdbc.query(sql.toString(), params, rs -> {
            result.put(rs.getObject("day_date", LocalDate.class), rs.getLong("cnt"));
        });
        return result;
    }

    public record EntryDayCounts(
            long totalCount,
            long fulfilledCount,
            long unfulfilledCount,
            long needsCheckCount,
            long suspectedCount,
            long waitingCount) {
    }
}
