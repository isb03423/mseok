package com.mobility.mseok.domain.control.repository;

import java.sql.Types;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import com.mobility.mseok.domain.control.dto.AdminVehicleDetailResponse;
import com.mobility.mseok.domain.control.dto.AdminVehicleListResponse;
import com.mobility.mseok.domain.control.dto.VehicleVisitListResponse;
import com.mobility.mseok.domain.control.support.ControlSupport;

import lombok.RequiredArgsConstructor;

/**
 * 등록 차량 목록·상세 및 차량별 출입 이력 조회 저장소(ADM-02~04).
 */
@Repository
@RequiredArgsConstructor
public class AdminVehicleRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public VehicleSummaryCounts findSummaryCounts(Long scopeFacilityId, String region) {
        MapSqlParameterSource params = new MapSqlParameterSource();
        StringBuilder where = new StringBuilder("WHERE 1 = 1");
        appendVehicleScope(where, params, scopeFacilityId);
        if (region != null) {
            where.append(" AND f.region ILIKE ANY (ARRAY[:regionPatterns])");
            params.addValue("regionPatterns", ControlSupport.regionPatterns(region));
        }
        String reviewScopeCondition = scopeFacilityId != null
                ? " AND ve.facility_id = :scopeFacilityId"
                : "";

        String sql = """
                SELECT COUNT(*) AS total_count,
                       COUNT(*) FILTER (WHERE v.status = 'ACTIVE') AS active_count,
                       COUNT(*) FILTER (
                           WHERE EXISTS (
                               SELECT 1 FROM gps_track gt
                               WHERE gt.vehicle_id = v.vehicle_id AND gt.source = 'MOCK'
                           )
                       ) AS gps_equipped_count,
                       COUNT(*) FILTER (
                           WHERE v.status <> 'ACTIVE'
                              OR EXISTS (
                                  SELECT 1 FROM vehicle_entry ve
                                  WHERE ve.vehicle_id = v.vehicle_id
                                    AND ve.review_status IN ('PENDING', 'IN_PROGRESS')
                """ + reviewScopeCondition + """
                              )
                       ) AS needs_check_count
                FROM vehicle v
                LEFT JOIN facility f ON f.facility_id = v.home_facility_id
                """ + where;

        return jdbc.queryForObject(sql, params, (rs, rowNum) -> new VehicleSummaryCounts(
                rs.getLong("total_count"),
                rs.getLong("active_count"),
                rs.getLong("gps_equipped_count"),
                rs.getLong("needs_check_count")));
    }

    public List<String> findVehicleClasses(Long scopeFacilityId) {
        MapSqlParameterSource params = new MapSqlParameterSource();
        StringBuilder sql = new StringBuilder("""
                SELECT DISTINCT v.vehicle_class
                FROM vehicle v
                WHERE v.vehicle_class IS NOT NULL AND btrim(v.vehicle_class) <> ''
                """);
        // 차종 선택지의 조회 범위도 차량 목록과 일치시킨다.
        appendVehicleScope(sql, params, scopeFacilityId);
        sql.append(" ORDER BY v.vehicle_class");
        return jdbc.queryForList(sql.toString(), params, String.class);
    }

    public long countVehicles(Long scopeFacilityId, String region, String vehicleClass, String vehicleType,
            String status,
            Boolean gpsEquipped, String plateNumber, ControlSupport.TimeRange registeredRange) {
        MapSqlParameterSource params = new MapSqlParameterSource();
        String where = buildVehicleWhere(
                params, scopeFacilityId, region, vehicleClass, vehicleType, status, gpsEquipped, plateNumber,
                registeredRange);
        String sql = """
                SELECT COUNT(*)
                FROM vehicle v
                LEFT JOIN facility f ON f.facility_id = v.home_facility_id
                """ + where;
        Long count = jdbc.queryForObject(sql, params, Long.class);
        return count == null ? 0L : count;
    }

    public List<AdminVehicleListResponse.Item> findVehicles(Long scopeFacilityId, String region, String vehicleClass,
            String vehicleType,
            String status, Boolean gpsEquipped, String plateNumber, ControlSupport.TimeRange registeredRange,
            String orderByClause, long offset, int size) {
        MapSqlParameterSource params = new MapSqlParameterSource();
        String where = buildVehicleWhere(
                params, scopeFacilityId, region, vehicleClass, vehicleType, status, gpsEquipped, plateNumber,
                registeredRange);
        params.addValue("limit", size);
        params.addValue("offset", offset);

        String sql = """
                SELECT v.vehicle_id,
                       v.plate_no,
                       v.vehicle_type,
                       v.vehicle_class,
                       f.region,
                       EXISTS (
                           SELECT 1 FROM gps_track gt
                           WHERE gt.vehicle_id = v.vehicle_id AND gt.source = 'MOCK'
                       ) AS gps_equipped,
                       v.status,
                       v.registered_at
                FROM vehicle v
                LEFT JOIN facility f ON f.facility_id = v.home_facility_id
                """ + where + " ORDER BY " + orderByClause + " LIMIT :limit OFFSET :offset";

        return jdbc.query(sql, params, (rs, rowNum) -> new AdminVehicleListResponse.Item(
                rs.getLong("vehicle_id"),
                rs.getString("plate_no"),
                rs.getString("vehicle_class"),
                rs.getString("vehicle_type"),
                rs.getString("region"),
                rs.getBoolean("gps_equipped"),
                rs.getString("status"),
                ControlSupport.toKst(rs, "registered_at")));
    }

    public Optional<VehicleDetailRow> findVehicleDetail(long vehicleId) {
        String sql = """
                SELECT v.vehicle_id,
                       v.plate_no,
                       v.status,
                       v.vehicle_type,
                       v.vehicle_class,
                       v.home_facility_id,
                       f.region,
                       v.registered_at,
                       ua.user_name AS owner_name,
                       ua.phone AS owner_phone,
                       (
                           SELECT MAX(gt.received_at)
                           FROM gps_track gt
                           WHERE gt.vehicle_id = v.vehicle_id AND gt.source = 'MOCK'
                       ) AS gps_last_received_at
                FROM vehicle v
                JOIN user_account ua ON ua.user_id = v.owner_user_id
                LEFT JOIN facility f ON f.facility_id = v.home_facility_id
                WHERE v.vehicle_id = :vehicleId
                """;
        List<VehicleDetailRow> rows = jdbc.query(
                sql,
                new MapSqlParameterSource("vehicleId", vehicleId),
                (rs, rowNum) -> new VehicleDetailRow(
                        rs.getLong("vehicle_id"),
                        rs.getString("plate_no"),
                        rs.getString("status"),
                        rs.getString("vehicle_class"),
                        rs.getString("vehicle_type"),
                        ControlSupport.getNullableLong(rs, "home_facility_id"),
                        rs.getString("region"),
                        ControlSupport.toKst(rs, "registered_at"),
                        rs.getString("owner_name"),
                        rs.getString("owner_phone"),
                        ControlSupport.toKst(rs, "gps_last_received_at")));
        return rows.stream().findFirst();
    }

    public boolean existsVehicle(long vehicleId) {
        String sql = "SELECT EXISTS (SELECT 1 FROM vehicle WHERE vehicle_id = :vehicleId)";
        Boolean exists = jdbc.queryForObject(sql, new MapSqlParameterSource("vehicleId", vehicleId), Boolean.class);
        return Boolean.TRUE.equals(exists);
    }

    public boolean isVehicleAccessibleByFacility(long vehicleId, long facilityId) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("vehicleId", vehicleId)
                .addValue("facilityId", facilityId);
        String sql = """
                SELECT EXISTS (
                    SELECT 1
                    FROM vehicle v
                    WHERE v.vehicle_id = :vehicleId
                      AND (
                          v.home_facility_id = :facilityId
                          OR EXISTS (
                              SELECT 1 FROM vehicle_entry ve
                              WHERE ve.vehicle_id = v.vehicle_id AND ve.facility_id = :facilityId
                          )
                      )
                )
                """;
        Boolean accessible = jdbc.queryForObject(sql, params, Boolean.class);
        return Boolean.TRUE.equals(accessible);
    }

    public Optional<AdminVehicleDetailResponse.RecentEntry> findRecentEntry(long vehicleId, Long scopeFacilityId) {
        MapSqlParameterSource params = new MapSqlParameterSource("vehicleId", vehicleId);
        StringBuilder sql = new StringBuilder("""
                SELECT ve.entry_id,
                       ve.attempted_at,
                       ve.facility_id,
                       f.facility_name,
                       f.facility_type,
                       ve.judgment,
                       ve.judgment_reason
                FROM vehicle_entry ve
                JOIN facility f ON f.facility_id = ve.facility_id
                WHERE ve.vehicle_id = :vehicleId
                """);
        if (scopeFacilityId != null) {
            sql.append(" AND ve.facility_id = :scopeFacilityId");
            params.addValue("scopeFacilityId", scopeFacilityId);
        }
        sql.append(" ORDER BY ve.attempted_at DESC, ve.entry_id DESC LIMIT 1");

        List<AdminVehicleDetailResponse.RecentEntry> rows = jdbc.query(sql.toString(), params,
                (rs, rowNum) -> new AdminVehicleDetailResponse.RecentEntry(
                        rs.getLong("entry_id"),
                        ControlSupport.toKst(rs, "attempted_at"),
                        rs.getLong("facility_id"),
                        rs.getString("facility_name"),
                        rs.getString("facility_type"),
                        rs.getString("judgment"),
                        rs.getString("judgment_reason")));
        return rows.stream().findFirst();
    }

    public Optional<AdminVehicleDetailResponse.RecentDisinfection> findRecentDisinfection(
            long vehicleId, Long scopeFacilityId) {
        MapSqlParameterSource params = new MapSqlParameterSource("vehicleId", vehicleId);
        StringBuilder sql = new StringBuilder("""
                SELECT d.disinfection_id,
                       d.completed_at,
                       d.valid_until,
                       d.facility_id,
                       f.facility_name,
                       d.certificate_no
                FROM disinfection d
                JOIN facility f ON f.facility_id = d.facility_id
                WHERE d.vehicle_id = :vehicleId
                """);
        if (scopeFacilityId != null) {
            sql.append(" AND d.facility_id = :scopeFacilityId");
            params.addValue("scopeFacilityId", scopeFacilityId);
        }
        sql.append(" ORDER BY d.completed_at DESC, d.disinfection_id DESC LIMIT 1");

        List<AdminVehicleDetailResponse.RecentDisinfection> rows = jdbc.query(sql.toString(), params,
                (rs, rowNum) -> new AdminVehicleDetailResponse.RecentDisinfection(
                        rs.getLong("disinfection_id"),
                        ControlSupport.toKst(rs, "completed_at"),
                        ControlSupport.toKst(rs, "valid_until"),
                        rs.getLong("facility_id"),
                        rs.getString("facility_name"),
                        rs.getString("certificate_no")));
        return rows.stream().findFirst();
    }

    public long countVehicleVisits(long vehicleId, Long scopeFacilityId, ControlSupport.TimeRange timeRange) {
        MapSqlParameterSource params = new MapSqlParameterSource("vehicleId", vehicleId);
        String where = buildVehicleVisitWhere(params, scopeFacilityId, timeRange);
        String sql = "SELECT COUNT(*) FROM vehicle_entry ve " + where;
        Long count = jdbc.queryForObject(sql, params, Long.class);
        return count == null ? 0L : count;
    }

    public List<VehicleVisitListResponse.Item> findVehicleVisits(long vehicleId, Long scopeFacilityId,
            ControlSupport.TimeRange timeRange, long offset, int size) {
        MapSqlParameterSource params = new MapSqlParameterSource("vehicleId", vehicleId);
        String where = buildVehicleVisitWhere(params, scopeFacilityId, timeRange);
        params.addValue("limit", size);
        params.addValue("offset", offset);

        String sql = """
                SELECT ve.entry_id,
                       ve.attempted_at,
                       f.facility_name,
                       f.facility_type,
                       ve.judgment,
                       ve.judgment_reason,
                       COALESCE(ve.disinfection_id, vdd.issued_disinfection_id) AS disinfection_id,
                       d.certificate_no
                FROM vehicle_entry ve
                JOIN facility f ON f.facility_id = ve.facility_id
                LEFT JOIN visit_disinfection_draft vdd ON vdd.entry_id = ve.entry_id
                LEFT JOIN disinfection d ON d.disinfection_id = COALESCE(ve.disinfection_id, vdd.issued_disinfection_id)
                """ + where + """
                 ORDER BY ve.attempted_at DESC, ve.entry_id DESC
                LIMIT :limit OFFSET :offset
                """;

        return jdbc.query(sql, params, (rs, rowNum) -> new VehicleVisitListResponse.Item(
                rs.getLong("entry_id"),
                ControlSupport.toKst(rs, "attempted_at"),
                rs.getString("facility_name"),
                rs.getString("facility_type"),
                rs.getString("judgment"),
                rs.getString("judgment_reason"),
                ControlSupport.getNullableLong(rs, "disinfection_id"),
                rs.getString("certificate_no")));
    }

    private String buildVehicleWhere(MapSqlParameterSource params, Long scopeFacilityId, String region,
            String vehicleClass, String vehicleType, String status, Boolean gpsEquipped, String plateNumber,
            ControlSupport.TimeRange registeredRange) {
        StringBuilder where = new StringBuilder("WHERE 1 = 1");
        appendVehicleScope(where, params, scopeFacilityId);
        if (region != null) {
            where.append(" AND f.region ILIKE ANY (ARRAY[:regionPatterns])");
            params.addValue("regionPatterns", ControlSupport.regionPatterns(region));
        }
        if (vehicleClass != null) {
            where.append(" AND v.vehicle_class = :vehicleClass");
            params.addValue("vehicleClass", vehicleClass);
        }
        if (vehicleType != null) {
            where.append(" AND v.vehicle_type = :vehicleType");
            params.addValue("vehicleType", vehicleType);
        }
        if (status != null) {
            where.append(" AND v.status = :status");
            params.addValue("status", status);
        }
        if (gpsEquipped != null) {
            if (gpsEquipped) {
                where.append(" AND EXISTS (SELECT 1 FROM gps_track gt "
                        + "WHERE gt.vehicle_id = v.vehicle_id AND gt.source = 'MOCK')");
            } else {
                where.append(" AND NOT EXISTS (SELECT 1 FROM gps_track gt "
                        + "WHERE gt.vehicle_id = v.vehicle_id AND gt.source = 'MOCK')");
            }
        }
        if (plateNumber != null) {
            where.append(" AND v.plate_no ILIKE :platePattern ESCAPE '\\'");
            params.addValue("platePattern", "%" + ControlSupport.escapeLike(plateNumber) + "%");
        }
        if (registeredRange.start() != null) {
            where.append(" AND v.registered_at >= :registeredFrom");
            params.addValue("registeredFrom", registeredRange.start(), Types.TIMESTAMP_WITH_TIMEZONE);
        }
        if (registeredRange.end() != null) {
            where.append(registeredRange.endExclusive()
                    ? " AND v.registered_at < :registeredTo"
                    : " AND v.registered_at <= :registeredTo");
            params.addValue("registeredTo", registeredRange.end(), Types.TIMESTAMP_WITH_TIMEZONE);
        }
        return where.toString();
    }

    private void appendVehicleScope(StringBuilder where, MapSqlParameterSource params, Long scopeFacilityId) {
        if (scopeFacilityId != null) {
            where.append("""
                     AND (
                         v.home_facility_id = :scopeFacilityId
                         OR EXISTS (
                             SELECT 1 FROM vehicle_entry ve
                             WHERE ve.vehicle_id = v.vehicle_id AND ve.facility_id = :scopeFacilityId
                         )
                     )
                    """);
            params.addValue("scopeFacilityId", scopeFacilityId);
        }
    }

    private String buildVehicleVisitWhere(MapSqlParameterSource params, Long scopeFacilityId,
            ControlSupport.TimeRange timeRange) {
        StringBuilder where = new StringBuilder("WHERE ve.vehicle_id = :vehicleId");
        if (scopeFacilityId != null) {
            where.append(" AND ve.facility_id = :scopeFacilityId");
            params.addValue("scopeFacilityId", scopeFacilityId);
        }
        if (timeRange.start() != null) {
            where.append(" AND ve.attempted_at >= :fromAt");
            params.addValue("fromAt", timeRange.start(), Types.TIMESTAMP_WITH_TIMEZONE);
        }
        if (timeRange.end() != null) {
            where.append(timeRange.endExclusive() ? " AND ve.attempted_at < :toAt" : " AND ve.attempted_at <= :toAt");
            params.addValue("toAt", timeRange.end(), Types.TIMESTAMP_WITH_TIMEZONE);
        }
        return where.toString();
    }

    public record VehicleSummaryCounts(
            long totalCount,
            long activeCount,
            long gpsEquippedCount,
            long needsCheckCount) {
    }

    public record VehicleDetailRow(
            long vehicleId,
            String plateNo,
            String status,
            String vehicleClass,
            String vehicleType,
            Long homeFacilityId,
            String region,
            OffsetDateTime registeredAt,
            String ownerName,
            String ownerPhone,
            OffsetDateTime gpsLastReceivedAt) {
    }
}
