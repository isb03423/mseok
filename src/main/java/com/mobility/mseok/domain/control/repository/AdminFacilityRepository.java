package com.mobility.mseok.domain.control.repository;

import java.sql.Types;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import com.mobility.mseok.domain.control.dto.AdminFacilityDetailResponse;
import com.mobility.mseok.domain.control.dto.AdminFacilityListResponse;
import com.mobility.mseok.domain.control.dto.MafraFacilityRecord;
import com.mobility.mseok.domain.control.support.ControlSupport;
import com.mobility.mseok.domain.facility.enums.FacilityType;

import lombok.RequiredArgsConstructor;

/**
 * 방역시설 현황·지도·상세 조회 저장소(ADM-09, ADM-10).
 */
@Repository
@RequiredArgsConstructor
public class AdminFacilityRepository {

    static final String FACILITY_STATUS = """
            CASE WHEN f.mafra_key IS NOT NULL THEN 'UNKNOWN'
                 WHEN NOT f.is_active THEN 'STOPPED'
                 WHEN f.inspection_in_progress THEN 'INSPECTING' ELSE 'NORMAL' END
            """;

    private static final String TODAY_COUNT_EXPR = """
            CASE
                WHEN f.facility_type = 'DISINFECTION_HUB' THEN (
                    SELECT COUNT(*) FROM disinfection d
                    WHERE d.facility_id = f.facility_id
                      AND d.completed_at >= :todayStart
                      AND d.completed_at < :tomorrowStart
                )
                ELSE (
                    SELECT COUNT(*) FROM vehicle_entry ve
                    WHERE ve.facility_id = f.facility_id
                      AND ve.attempted_at >= :todayStart
                      AND ve.attempted_at < :tomorrowStart
                )
            END
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public FacilitySummaryCounts findSummaryCounts(String facilityType, String region,
            OffsetDateTime todayStart, OffsetDateTime tomorrowStart) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("todayStart", todayStart, Types.TIMESTAMP_WITH_TIMEZONE)
                .addValue("tomorrowStart", tomorrowStart, Types.TIMESTAMP_WITH_TIMEZONE);
        StringBuilder where = new StringBuilder("WHERE ");
        appendTypeFilter(where, params, facilityType);
        if (region != null) {
            where.append(" AND f.region ILIKE ANY (ARRAY[:regionPatterns])");
            params.addValue("regionPatterns", ControlSupport.regionPatterns(region));
        }

        String sql = """
                SELECT COUNT(*) AS total_count,
                       COUNT(*) FILTER (WHERE f.mafra_key IS NULL AND f.is_active
                                            AND NOT f.inspection_in_progress) AS normal_count,
                       COUNT(*) FILTER (WHERE f.mafra_key IS NULL AND f.is_active
                                            AND f.inspection_in_progress) AS inspecting_count,
                       COUNT(*) FILTER (WHERE f.mafra_key IS NULL AND NOT f.is_active) AS stopped_count,
                       COALESCE(SUM(
                """ + TODAY_COUNT_EXPR + """
                       ), 0) AS today_processed_count
                FROM facility f
                """ + where;

        return jdbc.queryForObject(sql, params, (rs, rowNum) -> new FacilitySummaryCounts(
                rs.getLong("total_count"),
                rs.getLong("normal_count"),
                rs.getLong("inspecting_count"),
                rs.getLong("stopped_count"),
                rs.getLong("today_processed_count")));
    }

    public List<AdminFacilityListResponse.MapMarker> findMapMarkers(String facilityType, String region, String keyword,
            String operationalStatus, OffsetDateTime todayStart, OffsetDateTime tomorrowStart) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("todayStart", todayStart, Types.TIMESTAMP_WITH_TIMEZONE)
                .addValue("tomorrowStart", tomorrowStart, Types.TIMESTAMP_WITH_TIMEZONE);
        String where = buildFacilityWhere(params, facilityType, region, keyword, operationalStatus);

        String sql = """
                SELECT f.facility_id,
                       f.facility_name,
                       f.facility_type,
                       f.region,
                       f.latitude,
                       f.longitude,
                """ + FACILITY_STATUS + """
                        AS operational_status,
                       f.last_inspected_date,
                """ + TODAY_COUNT_EXPR + """
                        AS today_count
                FROM facility f
                """ + where + " ORDER BY f.facility_name ASC, f.facility_id ASC";

        return jdbc.query(sql, params, (rs, rowNum) -> new AdminFacilityListResponse.MapMarker(
                rs.getLong("facility_id"),
                rs.getString("facility_name"),
                rs.getString("facility_type"),
                rs.getString("region"),
                ControlSupport.getNullableBigDecimal(rs, "latitude"),
                ControlSupport.getNullableBigDecimal(rs, "longitude"),
                rs.getString("operational_status"),
                rs.getLong("today_count")));
    }

    public long countFacilities(String facilityType, String region, String keyword, String operationalStatus) {
        MapSqlParameterSource params = new MapSqlParameterSource();
        String where = buildFacilityWhere(params, facilityType, region, keyword, operationalStatus);
        String sql = "SELECT COUNT(*) FROM facility f " + where;
        Long count = jdbc.queryForObject(sql, params, Long.class);
        return count == null ? 0L : count;
    }

    public List<AdminFacilityListResponse.Item> findFacilities(String facilityType, String region, String keyword,
            String operationalStatus, OffsetDateTime todayStart, OffsetDateTime tomorrowStart, long offset, int size) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("todayStart", todayStart, Types.TIMESTAMP_WITH_TIMEZONE)
                .addValue("tomorrowStart", tomorrowStart, Types.TIMESTAMP_WITH_TIMEZONE)
                .addValue("limit", size)
                .addValue("offset", offset);
        String where = buildFacilityWhere(params, facilityType, region, keyword, operationalStatus);

        String sql = """
                SELECT f.facility_id,
                       f.facility_name,
                       f.region,
                       f.address,
                       f.operating_hours,
                       f.public_contact_phone,
                """ + FACILITY_STATUS + """
                        AS operational_status,
                       f.last_inspected_date,
                """ + TODAY_COUNT_EXPR + """
                        AS today_count
                FROM facility f
                """ + where + " ORDER BY f.facility_name ASC, f.facility_id ASC LIMIT :limit OFFSET :offset";

        return jdbc.query(sql, params, (rs, rowNum) -> new AdminFacilityListResponse.Item(
                rs.getLong("facility_id"),
                rs.getString("facility_name"),
                rs.getString("region"),
                rs.getString("operational_status"),
                rs.getLong("today_count"),
                rs.getObject("last_inspected_date", java.time.LocalDate.class),
                rs.getString("address"),
                rs.getString("operating_hours"),
                rs.getString("public_contact_phone")));
    }

    public Optional<AdminFacilityDetailResponse> findFacilityDetail(long facilityId,
            OffsetDateTime todayStart, OffsetDateTime tomorrowStart) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("facilityId", facilityId)
                .addValue("todayStart", todayStart, Types.TIMESTAMP_WITH_TIMEZONE)
                .addValue("tomorrowStart", tomorrowStart, Types.TIMESTAMP_WITH_TIMEZONE);

        String sql = """
                SELECT f.facility_id,
                       f.facility_name,
                       f.facility_type,
                       f.facility_subtype,
                       f.region,
                       f.address,
                       f.latitude,
                       f.longitude,
                """ + FACILITY_STATUS + """
                        AS operational_status,
                       f.last_inspected_date,
                       f.is_high_risk,
                """ + TODAY_COUNT_EXPR + """
                        AS today_count
                FROM facility f
                WHERE f.facility_id = :facilityId
                """;

        List<AdminFacilityDetailResponse> rows = jdbc.query(sql, params,
                (rs, rowNum) -> new AdminFacilityDetailResponse(
                        rs.getLong("facility_id"),
                        rs.getString("facility_name"),
                        rs.getString("facility_type"),
                        rs.getString("facility_subtype"),
                        rs.getString("region"),
                        rs.getString("address"),
                        ControlSupport.getNullableBigDecimal(rs, "latitude"),
                        ControlSupport.getNullableBigDecimal(rs, "longitude"),
                        rs.getString("operational_status"),
                        rs.getBoolean("is_high_risk"),
                        rs.getObject("last_inspected_date", java.time.LocalDate.class),
                        rs.getLong("today_count")));
        return rows.stream().findFirst();
    }

    public boolean tryLockSync(FacilityType facilityType) {
        int dataset = facilityType == FacilityType.DISINFECTION_HUB ? 1 : 2;
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT pg_try_advisory_xact_lock(50311, :dataset)",
                new MapSqlParameterSource("dataset", dataset), Boolean.class));
    }

    public OffsetDateTime findLastSyncedAt(String facilityType) {
        StringBuilder where = new StringBuilder("WHERE ");
        MapSqlParameterSource params = new MapSqlParameterSource();
        appendTypeFilter(where, params, facilityType);
        return jdbc.queryForObject("SELECT MAX(f.mafra_synced_at) AS last_sync FROM facility f " + where,
                params, (rs, rowNum) -> ControlSupport.toKst(rs, "last_sync"));
    }

    public List<String> findCatalogProvinces(String facilityType) {
        StringBuilder where = new StringBuilder("WHERE ");
        MapSqlParameterSource params = new MapSqlParameterSource();
        appendTypeFilter(where, params, facilityType);
        return jdbc.queryForList("""
                SELECT DISTINCT split_part(f.region, ' ', 1) AS province FROM facility f
                """ + where + " AND f.mafra_key IS NOT NULL ORDER BY province", params, String.class);
    }

    public void replaceMafraCatalog(FacilityType type, List<MafraFacilityRecord> facilities, OffsetDateTime syncedAt) {
        String insert = """
                INSERT INTO facility (facility_type, facility_name, address, region, latitude, longitude,
                                      operating_hours, public_contact_phone, mafra_key, mafra_synced_at)
                VALUES (:type, :name, :address, :region, :latitude, :longitude, :hours, :phone, :sourceKey, :syncedAt)
                ON CONFLICT (facility_type, mafra_key) DO UPDATE
                SET address = EXCLUDED.address, facility_name = EXCLUDED.facility_name, region = EXCLUDED.region,
                    latitude = EXCLUDED.latitude, longitude = EXCLUDED.longitude, updated_at = now(),
                    operating_hours = EXCLUDED.operating_hours, public_contact_phone = EXCLUDED.public_contact_phone,
                    mafra_synced_at = EXCLUDED.mafra_synced_at, catalog_visible = TRUE
                """;
        MapSqlParameterSource[] params = facilities.stream().map(facility -> new MapSqlParameterSource()
                .addValue("type", type.name())
                .addValue("name", facility.name())
                .addValue("address", facility.address())
                .addValue("region", facility.region())
                .addValue("latitude", facility.latitude(), Types.NUMERIC)
                .addValue("longitude", facility.longitude(), Types.NUMERIC)
                .addValue("hours", facility.operatingHours())
                .addValue("phone", facility.publicContactPhone())
                .addValue("sourceKey", facility.sourceKey())
                .addValue("syncedAt", syncedAt, Types.TIMESTAMP_WITH_TIMEZONE)).toArray(MapSqlParameterSource[]::new);
        jdbc.batchUpdate(insert, params);

        // 소독·출입 이력과 차량·관리자 연결에 쓰는 기존 시설 ID는 보존한다.
        jdbc.update("""
                UPDATE facility SET catalog_visible = FALSE, updated_at = now()
                WHERE facility_type = :type AND catalog_visible
                  AND ((mafra_key IS NOT NULL AND mafra_key NOT IN (:keys))
                       OR (mafra_key IS NULL AND (
                           (facility_name LIKE '[시드] %' AND address LIKE 'BIONEX 합성 주소 %')
                           OR facility_name LIKE '[경로시드] %'
                       )))
                """, new MapSqlParameterSource("type", type.name())
                .addValue("keys", facilities.stream().map(MafraFacilityRecord::sourceKey).toList()));
    }

    private String buildFacilityWhere(MapSqlParameterSource params, String facilityType, String region,
            String keyword, String operationalStatus) {
        StringBuilder where = new StringBuilder("WHERE ");
        appendTypeFilter(where, params, facilityType);
        if (region != null) {
            where.append(" AND f.region ILIKE ANY (ARRAY[:regionPatterns])");
            params.addValue("regionPatterns", ControlSupport.regionPatterns(region));
        }
        if (keyword != null) {
            where.append(" AND (f.facility_name ILIKE :keywordPattern ESCAPE '\\' "
                    + "OR COALESCE(f.address, '') ILIKE :keywordPattern ESCAPE '\\')");
            params.addValue("keywordPattern", "%" + ControlSupport.escapeLike(keyword) + "%");
        }
        if (operationalStatus != null) {
            where.append(" AND (").append(FACILITY_STATUS).append(") = :status");
            params.addValue("status", operationalStatus);
        }
        return where.toString();
    }

    private void appendTypeFilter(StringBuilder where, MapSqlParameterSource params, String facilityType) {
        where.append("f.catalog_visible AND ");
        if (facilityType != null) {
            where.append("f.facility_type = :facilityType");
            params.addValue("facilityType", facilityType);
        } else {
            where.append("f.facility_type IN ('DISINFECTION_HUB', 'CHECKPOINT')");
        }
    }

    public record FacilitySummaryCounts(
            long totalCount,
            long normalCount,
            long inspectingCount,
            long stoppedCount,
            long todayProcessedCount) {
    }
}
