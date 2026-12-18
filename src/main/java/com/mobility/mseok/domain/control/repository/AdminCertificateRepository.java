package com.mobility.mseok.domain.control.repository;

import java.sql.Types;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import com.mobility.mseok.domain.control.dto.AdminCertificateListResponse;
import com.mobility.mseok.domain.control.support.ControlSupport;

import lombok.RequiredArgsConstructor;

/**
 * 관할 소독필증 목록·상세 조회 저장소(ADM-11, ADM-12).
 * 미발급 소독 행(certificate_no IS NULL)은 소독필증 조회 대상에서 제외한다.
 */
@Repository
@RequiredArgsConstructor
public class AdminCertificateRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public CertificateSummaryCounts findSummaryCounts(Long facilityId, List<String> regions, OffsetDateTime now,
            OffsetDateTime todayStart, OffsetDateTime tomorrowStart) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("now", now, Types.TIMESTAMP_WITH_TIMEZONE)
                .addValue("todayStart", todayStart, Types.TIMESTAMP_WITH_TIMEZONE)
                .addValue("tomorrowStart", tomorrowStart, Types.TIMESTAMP_WITH_TIMEZONE);
        StringBuilder where = new StringBuilder("WHERE d.certificate_no IS NOT NULL");
        if (facilityId != null) {
            where.append(" AND d.facility_id = :facilityId");
            params.addValue("facilityId", facilityId);
        }
        appendRegionFilter(params, where, regions);

        String sql = """
                SELECT COUNT(*) AS total_count,
                       COUNT(*) FILTER (WHERE d.certificate_at >= :todayStart AND d.certificate_at < :tomorrowStart)
                           AS today_issued_count,
                       COUNT(*) FILTER (WHERE d.valid_until > :now) AS valid_count,
                       COUNT(*) FILTER (WHERE d.valid_until <= :now) AS expired_count
                FROM disinfection d
                JOIN facility f ON f.facility_id = d.facility_id
                """ + where;

        return jdbc.queryForObject(sql, params, (rs, rowNum) -> new CertificateSummaryCounts(
                rs.getLong("total_count"),
                rs.getLong("today_issued_count"),
                rs.getLong("valid_count"),
                rs.getLong("expired_count")));
    }

    public long countCertificates(ControlSupport.TimeRange timeRange, Long facilityId, List<String> regions,
            String keyword,
            String status, OffsetDateTime now) {
        MapSqlParameterSource params = new MapSqlParameterSource();
        String where = buildWhere(params, timeRange, facilityId, regions, keyword, status, now);
        String sql = "SELECT COUNT(*) FROM disinfection d JOIN facility f ON f.facility_id = d.facility_id " + where;
        Long count = jdbc.queryForObject(sql, params, Long.class);
        return count == null ? 0L : count;
    }

    public List<AdminCertificateListResponse.Item> findCertificates(ControlSupport.TimeRange timeRange,
            Long facilityId, List<String> regions, String keyword, String status, OffsetDateTime now, long offset,
            int size) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("now", now, Types.TIMESTAMP_WITH_TIMEZONE)
                .addValue("limit", size)
                .addValue("offset", offset);
        String where = buildWhere(params, timeRange, facilityId, regions, keyword, status, now);

        String sql = """
                SELECT d.disinfection_id,
                       d.certificate_at,
                       d.plate_no,
                       d.certificate_no,
                       f.facility_name,
                       CASE WHEN d.valid_until > :now THEN 'VALID' ELSE 'EXPIRED' END AS status
                FROM disinfection d
                JOIN facility f ON f.facility_id = d.facility_id
                """ + where + " ORDER BY d.certificate_at DESC, d.disinfection_id DESC LIMIT :limit OFFSET :offset";

        return jdbc.query(sql, params, (rs, rowNum) -> new AdminCertificateListResponse.Item(
                rs.getLong("disinfection_id"),
                ControlSupport.toKst(rs, "certificate_at"),
                rs.getString("plate_no"),
                rs.getString("certificate_no"),
                rs.getString("facility_name"),
                rs.getString("status")));
    }

    public Optional<CertificateDetailRow> findCertificateDetail(long certificateId, OffsetDateTime now) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("certificateId", certificateId)
                .addValue("now", now, Types.TIMESTAMP_WITH_TIMEZONE);

        String sql = """
                SELECT d.disinfection_id,
                       d.certificate_no,
                       d.plate_no,
                       COALESCE(d.vehicle_type, v.vehicle_type, vdd.vehicle_type) AS vehicle_type,
                       COALESCE(d.driver_name, vdd.driver_name, u.user_name) AS driver_name,
                       COALESCE(d.driver_phone, vdd.driver_phone, u.phone) AS driver_phone,
                       f.facility_name,
                       f.region,
                       d.completed_at,
                       d.valid_until,
                       COALESCE(d.disinfection_note, vdd.disinfection_note) AS disinfection_note,
                       COALESCE(d.route_from, vdd.route_from) AS route_from,
                       COALESCE(d.route_to, vdd.route_to) AS route_to,
                       CASE WHEN d.valid_until > :now THEN 'VALID' ELSE 'EXPIRED' END AS status
                FROM disinfection d
                JOIN facility f ON f.facility_id = d.facility_id
                LEFT JOIN vehicle v ON v.vehicle_id = d.vehicle_id
                LEFT JOIN user_account u ON u.user_id = v.owner_user_id
                LEFT JOIN visit_disinfection_draft vdd ON vdd.issued_disinfection_id = d.disinfection_id
                WHERE d.disinfection_id = :certificateId
                  AND d.certificate_no IS NOT NULL
                """;

        List<CertificateDetailRow> rows = jdbc.query(sql, params, (rs, rowNum) -> new CertificateDetailRow(
                rs.getLong("disinfection_id"),
                rs.getString("certificate_no"),
                rs.getString("plate_no"),
                rs.getString("vehicle_type"),
                rs.getString("driver_name"),
                rs.getString("driver_phone"),
                rs.getString("facility_name"),
                rs.getString("region"),
                ControlSupport.toKst(rs, "completed_at"),
                ControlSupport.toKst(rs, "valid_until"),
                rs.getString("disinfection_note"),
                rs.getString("route_from"),
                rs.getString("route_to"),
                rs.getString("status")));
        return rows.stream().findFirst();
    }

    private String buildWhere(MapSqlParameterSource params, ControlSupport.TimeRange timeRange, Long facilityId,
            List<String> regions, String keyword, String status, OffsetDateTime now) {
        StringBuilder where = new StringBuilder("WHERE d.certificate_no IS NOT NULL");
        if (timeRange.start() != null) {
            where.append(" AND d.certificate_at >= :fromAt");
            params.addValue("fromAt", timeRange.start(), Types.TIMESTAMP_WITH_TIMEZONE);
        }
        if (timeRange.end() != null) {
            where.append(timeRange.endExclusive()
                    ? " AND d.certificate_at < :toAt"
                    : " AND d.certificate_at <= :toAt");
            params.addValue("toAt", timeRange.end(), Types.TIMESTAMP_WITH_TIMEZONE);
        }
        if (facilityId != null) {
            where.append(" AND d.facility_id = :facilityId");
            params.addValue("facilityId", facilityId);
        }
        appendRegionFilter(params, where, regions);
        if (keyword != null) {
            String normalizedPlate = ControlSupport.normalizeSearchPlate(keyword);
            where.append(" AND (d.certificate_no ILIKE :keywordPattern ESCAPE '\\' "
                    + "OR d.plate_no ILIKE :platePattern ESCAPE '\\')");
            params.addValue("keywordPattern", "%" + ControlSupport.escapeLike(keyword) + "%");
            params.addValue("platePattern", "%" + ControlSupport.escapeLike(
                    normalizedPlate == null ? keyword : normalizedPlate) + "%");
        }
        if ("VALID".equals(status)) {
            where.append(" AND d.valid_until > :statusNow");
            params.addValue("statusNow", now, Types.TIMESTAMP_WITH_TIMEZONE);
        } else if ("EXPIRED".equals(status)) {
            where.append(" AND d.valid_until <= :statusNow");
            params.addValue("statusNow", now, Types.TIMESTAMP_WITH_TIMEZONE);
        }
        return where.toString();
    }

    private static void appendRegionFilter(MapSqlParameterSource params, StringBuilder where, List<String> regions) {
        if (regions.isEmpty()) {
            return;
        }
        // 시설마다 지역 표기가 다를 수 있어 지역명과 주소를 모두 사용합니다.
        where.append(" AND (f.region ILIKE ANY (ARRAY[:regionPatterns])"
                + " OR f.address ILIKE ANY (ARRAY[:regionPatterns]))");
        params.addValue("regionPatterns", regions.stream()
                .map(region -> "%" + ControlSupport.escapeLike(region) + "%").toList());
    }

    public record CertificateSummaryCounts(
            long totalCount,
            long todayIssuedCount,
            long validCount,
            long expiredCount) {
    }

    public record CertificateDetailRow(
            long certificateId,
            String certificateNo,
            String plateNumber,
            String vehicleType,
            String driverName,
            String driverPhone,
            String facilityName,
            String region,
            OffsetDateTime disinfectedAt,
            OffsetDateTime validUntil,
            String disinfectionNote,
            String routeFrom,
            String routeTo,
            String status) {
    }
}
