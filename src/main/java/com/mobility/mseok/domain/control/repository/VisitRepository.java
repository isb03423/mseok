package com.mobility.mseok.domain.control.repository;

import java.sql.Types;
import java.time.OffsetDateTime;
import java.util.List;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import com.mobility.mseok.domain.control.dto.AdminVisitListResponse;
import com.mobility.mseok.domain.control.support.ControlSupport;

import lombok.RequiredArgsConstructor;

/**
 * 관할 및 거점 차량 출입 이력 조회 저장소(ADM-05, HUB-11).
 */
@Repository
@RequiredArgsConstructor
public class VisitRepository {

    // 미인식만 제외하고, 판정에 사용하지 않은 저신뢰도 OCR 번호는 조회 대상으로 유지한다.
    static final String RECOGNIZED_PLATE_JOIN = """
            JOIN plate_recognition pr ON pr.recognition_id = ve.recognition_id
                AND COALESCE(pr.corrected_plate, ve.plate_no, pr.recognized_plate) IS NOT NULL
            """;

    // 탐지 조회 여부는 출입 통계의 차량번호 조건과 분리해 방문의 탐지 유형으로 결정한다.
    static final String RECOGNITION_JOIN = """
            JOIN plate_recognition pr ON pr.recognition_id = ve.recognition_id
            """;

    static final String ISSUED_CERTIFICATE_JOIN = """
            LEFT JOIN disinfection di
                   ON di.entry_id = ve.entry_id
                  AND di.certificate_no IS NOT NULL
            """;
    static final String JUDGMENT_CERTIFICATE_JOIN = """
            LEFT JOIN disinfection de
                   ON de.disinfection_id = ve.disinfection_id
                  AND de.certificate_no IS NOT NULL
            """;
    // 거점은 방문 당시 판정과 별개로 해당 방문에 연결된 완료 기록만 센다.
    // disinfection.entry_id는 고유하므로 같은 차량이 다시 방문해도 이전 소독이 합산되지 않는다.
    static final String PROCESSING_JOIN = """
            JOIN facility f ON f.facility_id = ve.facility_id
            LEFT JOIN disinfection di ON di.entry_id = ve.entry_id
            CROSS JOIN LATERAL (
                SELECT CASE
                    WHEN f.facility_type <> 'DISINFECTION_HUB' THEN ve.judgment
                    WHEN di.disinfection_id IS NOT NULL THEN 'FULFILLED'
                    WHEN ve.judgment_reason IN ('RECOGNITION_FAIL', 'UNREGISTERED') THEN 'NEEDS_CHECK'
                    ELSE 'UNFULFILLED'
                END AS judgment
            ) processing
            """;
    private static final String CONFIRMED_CONDITION = """
            (processing.judgment = 'FULFILLED'
                OR (f.facility_type <> 'DISINFECTION_HUB' AND di.certificate_no IS NOT NULL))
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public VisitSummaryCounts findSummaryCounts(Long facilityId, String facilityType, String region,
            OffsetDateTime todayStart, OffsetDateTime tomorrowStart, OffsetDateTime yesterdayStart) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("todayStart", todayStart, Types.TIMESTAMP_WITH_TIMEZONE)
                .addValue("tomorrowStart", tomorrowStart, Types.TIMESTAMP_WITH_TIMEZONE)
                .addValue("yesterdayStart", yesterdayStart, Types.TIMESTAMP_WITH_TIMEZONE);

        StringBuilder where = new StringBuilder("WHERE 1 = 1");
        if (facilityId != null) {
            where.append(" AND ve.facility_id = :facilityId");
            params.addValue("facilityId", facilityId);
        }
        if (facilityType != null) {
            where.append(" AND f.facility_type = :facilityType");
            params.addValue("facilityType", facilityType);
        }
        if (region != null) {
            where.append(" AND f.region ILIKE ANY (ARRAY[:regionPatterns])");
            params.addValue("regionPatterns", ControlSupport.regionPatterns(region));
        }

        String sql = """
                SELECT COUNT(*) FILTER (WHERE ve.attempted_at >= :todayStart AND ve.attempted_at < :tomorrowStart)
                           AS today_count,
                       COUNT(*) FILTER (WHERE ve.attempted_at >= :yesterdayStart AND ve.attempted_at < :todayStart)
                           AS yesterday_count,
                       COUNT(*) FILTER (
                           WHERE ve.attempted_at >= :todayStart AND ve.attempted_at < :tomorrowStart
                             AND %1$s
                       ) AS today_confirmed,
                       COUNT(*) FILTER (
                           WHERE ve.attempted_at >= :yesterdayStart AND ve.attempted_at < :todayStart
                             AND %1$s
                       ) AS yesterday_confirmed,
                       COUNT(*) FILTER (
                           WHERE ve.attempted_at >= :todayStart AND ve.attempted_at < :tomorrowStart
                             AND NOT %1$s
                       ) AS today_unconfirmed,
                       COUNT(*) FILTER (
                           WHERE ve.attempted_at >= :yesterdayStart AND ve.attempted_at < :todayStart
                             AND NOT %1$s
                       ) AS yesterday_unconfirmed,
                       COUNT(*) AS cumulative_count
                FROM vehicle_entry ve
                """.formatted(CONFIRMED_CONDITION) + RECOGNIZED_PLATE_JOIN + PROCESSING_JOIN + where;

        return jdbc.queryForObject(sql, params, (rs, rowNum) -> new VisitSummaryCounts(
                rs.getLong("today_count"),
                rs.getLong("yesterday_count"),
                rs.getLong("today_confirmed"),
                rs.getLong("yesterday_confirmed"),
                rs.getLong("today_unconfirmed"),
                rs.getLong("yesterday_unconfirmed"),
                rs.getLong("cumulative_count")));
    }

    public long countVisits(Long facilityId, ControlSupport.TimeRange timeRange, String facilityType, String region,
            String facilityName, String plateNumber, String disinfectionStatus) {
        MapSqlParameterSource params = new MapSqlParameterSource();
        String where = buildVisitWhere(params, facilityId, timeRange, facilityType, region,
                facilityName, plateNumber, disinfectionStatus);
        String sql = """
                SELECT COUNT(*)
                FROM vehicle_entry ve
                """ + RECOGNIZED_PLATE_JOIN + PROCESSING_JOIN + where;
        Long count = jdbc.queryForObject(sql, params, Long.class);
        return count == null ? 0L : count;
    }

    public List<AdminVisitListResponse.Item> findVisits(Long facilityId, ControlSupport.TimeRange timeRange,
            String facilityType, String region, String facilityName, String plateNumber,
            String disinfectionStatus, String orderByClause, long offset, int size) {
        MapSqlParameterSource params = new MapSqlParameterSource();
        String where = buildVisitWhere(params, facilityId, timeRange, facilityType, region,
                facilityName, plateNumber, disinfectionStatus);
        params.addValue("limit", size);
        params.addValue("offset", offset);

        // 이전 유효 필증은 미리보기를 허용하되 거점 방문의 완료 여부와 분리한다.
        String sql = """
                SELECT ve.entry_id,
                       ve.attempted_at,
                       COALESCE(pr.corrected_plate, ve.plate_no, pr.recognized_plate) AS plate_no,
                       COALESCE(v.vehicle_type, di.vehicle_type) AS vehicle_type,
                       f.facility_name,
                       f.facility_type,
                       CASE WHEN %s THEN 'CONFIRMED' ELSE 'UNCONFIRMED' END
                           AS disinfection_status,
                       CASE WHEN di.certificate_no IS NOT NULL THEN di.disinfection_id
                            WHEN f.facility_type <> 'DISINFECTION_HUB' OR de.valid_until > ve.attempted_at
                            THEN de.disinfection_id END AS certificate_id
                FROM vehicle_entry ve
                """.formatted(CONFIRMED_CONDITION) + RECOGNIZED_PLATE_JOIN + PROCESSING_JOIN + """
                LEFT JOIN vehicle v ON v.vehicle_id = ve.vehicle_id
                """ + JUDGMENT_CERTIFICATE_JOIN + where + " ORDER BY " + orderByClause + " LIMIT :limit OFFSET :offset";

        return jdbc.query(sql, params, (rs, rowNum) -> new AdminVisitListResponse.Item(
                rs.getLong("entry_id"),
                ControlSupport.toKst(rs, "attempted_at"),
                rs.getString("plate_no"),
                rs.getString("vehicle_type"),
                rs.getString("facility_name"),
                rs.getString("facility_type"),
                rs.getString("disinfection_status"),
                ControlSupport.getNullableLong(rs, "certificate_id")));
    }

    private String buildVisitWhere(MapSqlParameterSource params, Long facilityId, ControlSupport.TimeRange timeRange,
            String facilityType, String region, String facilityName, String plateNumber,
            String disinfectionStatus) {
        StringBuilder where = new StringBuilder("WHERE 1 = 1");
        if (facilityId != null) {
            where.append(" AND ve.facility_id = :facilityId");
            params.addValue("facilityId", facilityId);
        }
        if (timeRange.start() != null) {
            where.append(" AND ve.attempted_at >= :fromAt");
            params.addValue("fromAt", timeRange.start(), Types.TIMESTAMP_WITH_TIMEZONE);
        }
        if (timeRange.end() != null) {
            where.append(timeRange.endExclusive() ? " AND ve.attempted_at < :toAt" : " AND ve.attempted_at <= :toAt");
            params.addValue("toAt", timeRange.end(), Types.TIMESTAMP_WITH_TIMEZONE);
        }
        if (facilityType != null) {
            where.append(" AND f.facility_type = :facilityType");
            params.addValue("facilityType", facilityType);
        }
        if (region != null) {
            where.append(" AND f.region ILIKE ANY (ARRAY[:regionPatterns])");
            params.addValue("regionPatterns", ControlSupport.regionPatterns(region));
        }
        if (facilityName != null) {
            where.append(" AND f.facility_name ILIKE :facilityNamePattern ESCAPE '\\'");
            params.addValue("facilityNamePattern", "%" + ControlSupport.escapeLike(facilityName) + "%");
        }
        if (plateNumber != null) {
            where.append(" AND COALESCE(pr.corrected_plate, ve.plate_no, pr.recognized_plate)"
                    + " ILIKE :platePattern ESCAPE '\\'");
            params.addValue("platePattern", "%" + ControlSupport.escapeLike(plateNumber) + "%");
        }
        if ("CONFIRMED".equals(disinfectionStatus)) {
            where.append(" AND ").append(CONFIRMED_CONDITION);
        } else if ("UNCONFIRMED".equals(disinfectionStatus)) {
            where.append(" AND NOT ").append(CONFIRMED_CONDITION);
        }
        return where.toString();
    }

    public record VisitSummaryCounts(
            long todayCount,
            long yesterdayCount,
            long todayConfirmed,
            long yesterdayConfirmed,
            long todayUnconfirmed,
            long yesterdayUnconfirmed,
            long cumulativeCount) {
    }
}
