package com.mobility.mseok.domain.control.repository;

import java.math.BigDecimal;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import com.mobility.mseok.domain.control.dto.AdminGpsRealtimeResponse;
import com.mobility.mseok.domain.control.dto.AdminGpsVehicleDetailResponse;
import com.mobility.mseok.domain.control.dto.AdminRouteVehicleListResponse;
import com.mobility.mseok.domain.control.dto.AdminVehicleGpsTracksResponse;
import com.mobility.mseok.domain.control.support.ControlSupport;

import lombok.RequiredArgsConstructor;

/**
 * GPS 관제·경로 조회 저장소(ADM-06~08).
 */
@Repository
@RequiredArgsConstructor
public class AdminGpsRepository {

    private static final String TRACK_IN_TRIP = """
            AND (NOT gt.trip_scoped OR EXISTS (
                SELECT 1 FROM driver_travel_plan tp WHERE tp.vehicle_id = gt.vehicle_id
                    AND gt.recorded_at >= tp.started_at AND (tp.ended_at IS NULL OR gt.recorded_at <= tp.ended_at)))
            """;

    private static final String REALTIME_STATUS_CTE = """
            WITH active_plan AS (
                SELECT vehicle_id, route_from, route_to, started_at
                FROM driver_travel_plan
                WHERE started_at <= COALESCE(:asOf, 'infinity'::timestamptz)
                  AND (ended_at IS NULL OR ended_at > :asOf)
            ), latest_gps AS (
                SELECT DISTINCT ON (gt.vehicle_id)
                       gt.vehicle_id,
                       gt.latitude,
                       gt.longitude,
                       gt.recorded_at,
                       gt.received_at,
                       gt.speed_kmh
                FROM gps_track gt
                JOIN active_plan p ON p.vehicle_id = gt.vehicle_id AND gt.recorded_at >= p.started_at
                WHERE gt.received_at <= COALESCE(:asOf, 'infinity'::timestamptz)
                ORDER BY gt.vehicle_id, gt.recorded_at DESC, gt.track_id DESC
            ),
            vehicle_gps_state AS (
                SELECT v.vehicle_id,
                       v.plate_no,
                       v.vehicle_type,
                       f.region,
                       lg.latitude,
                       lg.longitude,
                       lg.speed_kmh,
                       lg.received_at,
                       p.route_from,
                       p.route_to,
                       p.started_at,
                       CASE
                           WHEN lg.received_at IS NULL OR lg.received_at < :freshThreshold THEN 'NO_SIGNAL'
                           WHEN EXISTS (
                               SELECT 1 FROM vehicle_entry ve
                               WHERE ve.vehicle_id = v.vehicle_id
                                 AND ve.violation_type IS NOT NULL
                                 AND ((CAST(:asOf AS timestamptz) IS NULL
                                       AND ve.review_status IN ('PENDING', 'IN_PROGRESS'))
                                      OR (CAST(:asOf AS timestamptz) IS NOT NULL AND ve.violation_detected_at <= :asOf
                                          AND (ve.review_status IN ('PENDING', 'IN_PROGRESS')
                                               OR (ve.review_status = 'DONE' AND ve.reviewed_at > :asOf))))
                           ) THEN 'SUSPECTED'
                           WHEN COALESCE(lg.speed_kmh, 0) > 0 THEN 'DRIVING'
                           ELSE 'STOPPED'
                       END AS gps_status
                FROM vehicle v
                JOIN active_plan p ON p.vehicle_id = v.vehicle_id
                LEFT JOIN facility f ON f.facility_id = v.home_facility_id
                LEFT JOIN latest_gps lg ON lg.vehicle_id = v.vehicle_id
                WHERE v.status = 'ACTIVE' AND v.registered_at <= COALESCE(:asOf, 'infinity'::timestamptz)
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public RealtimeKpiCounts findRealtimeKpi(OffsetDateTime freshThreshold, String region) {
        return findKpiAt(freshThreshold, null, region);
    }

    public RealtimeKpiCounts findKpiAt(OffsetDateTime freshThreshold, OffsetDateTime asOf, String region) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("asOf", asOf, Types.TIMESTAMP_WITH_TIMEZONE)
                .addValue("freshThreshold", freshThreshold, Types.TIMESTAMP_WITH_TIMEZONE);
        StringBuilder sql = new StringBuilder(REALTIME_STATUS_CTE);
        if (region != null) {
            sql.append(" AND f.region ILIKE ANY (ARRAY[:regionPatterns])");
            params.addValue("regionPatterns", ControlSupport.regionPatterns(region));
        }
        sql.append("""
                )
                SELECT COUNT(*) AS total_count,
                       COUNT(*) FILTER (WHERE gps_status <> 'NO_SIGNAL') AS receiving_count,
                       COUNT(*) FILTER (WHERE gps_status = 'NO_SIGNAL') AS no_signal_count,
                       COUNT(*) FILTER (WHERE gps_status = 'DRIVING') AS driving_count,
                       COUNT(*) FILTER (WHERE gps_status = 'STOPPED') AS stopped_count,
                       COUNT(*) FILTER (WHERE gps_status = 'SUSPECTED') AS suspected_count
                FROM vehicle_gps_state
                """);
        return jdbc.queryForObject(sql.toString(), params, (rs, rowNum) -> new RealtimeKpiCounts(
                rs.getLong("total_count"),
                rs.getLong("receiving_count"),
                rs.getLong("no_signal_count"),
                rs.getLong("driving_count"),
                rs.getLong("stopped_count"),
                rs.getLong("suspected_count")));
    }

    public List<AdminGpsRealtimeResponse.MapMarker> findRealtimeMarkers(OffsetDateTime freshThreshold,
            Set<String> statuses, String plateNumber, String region) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("freshThreshold", freshThreshold, Types.TIMESTAMP_WITH_TIMEZONE);
        params.addValue("asOf", null, Types.TIMESTAMP_WITH_TIMEZONE);
        StringBuilder sql = new StringBuilder(REALTIME_STATUS_CTE);
        appendBaseFilters(sql, params, plateNumber, region);
        sql.append("""
                )
                SELECT vehicle_id, plate_no, gps_status, latitude, longitude
                FROM vehicle_gps_state
                WHERE latitude IS NOT NULL AND longitude IS NOT NULL
                """);
        if (statuses != null && !statuses.isEmpty()) {
            sql.append(" AND gps_status IN (:statuses)");
            params.addValue("statuses", statuses);
        }
        sql.append(" ORDER BY received_at DESC NULLS LAST, vehicle_id DESC");

        return jdbc.query(sql.toString(), params, (rs, rowNum) -> new AdminGpsRealtimeResponse.MapMarker(
                rs.getLong("vehicle_id"),
                rs.getString("plate_no"),
                rs.getString("gps_status"),
                ControlSupport.getNullableBigDecimal(rs, "latitude"),
                ControlSupport.getNullableBigDecimal(rs, "longitude")));
    }

    public long countRealtimeItems(OffsetDateTime freshThreshold, Set<String> statuses, String plateNumber,
            String region) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("freshThreshold", freshThreshold, Types.TIMESTAMP_WITH_TIMEZONE);
        params.addValue("asOf", null, Types.TIMESTAMP_WITH_TIMEZONE);
        StringBuilder sql = new StringBuilder(REALTIME_STATUS_CTE);
        appendBaseFilters(sql, params, plateNumber, region);
        sql.append(") SELECT COUNT(*) FROM vehicle_gps_state WHERE 1 = 1");
        if (statuses != null && !statuses.isEmpty()) {
            sql.append(" AND gps_status IN (:statuses)");
            params.addValue("statuses", statuses);
        }
        Long count = jdbc.queryForObject(sql.toString(), params, Long.class);
        return count == null ? 0L : count;
    }

    public List<AdminGpsRealtimeResponse.Item> findRealtimeItems(OffsetDateTime freshThreshold, Set<String> statuses,
            String plateNumber, String region, long offset, int size) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("freshThreshold", freshThreshold, Types.TIMESTAMP_WITH_TIMEZONE)
                .addValue("limit", size)
                .addValue("offset", offset);
        params.addValue("asOf", null, Types.TIMESTAMP_WITH_TIMEZONE);
        StringBuilder sql = new StringBuilder(REALTIME_STATUS_CTE);
        appendBaseFilters(sql, params, plateNumber, region);
        sql.append("""
                )
                SELECT vehicle_id, plate_no, vehicle_type, region, gps_status,
                       latitude, longitude, speed_kmh, received_at, route_from, route_to, started_at
                FROM vehicle_gps_state
                WHERE 1 = 1
                """);
        if (statuses != null && !statuses.isEmpty()) {
            sql.append(" AND gps_status IN (:statuses)");
            params.addValue("statuses", statuses);
        }
        sql.append(" ORDER BY received_at DESC NULLS LAST, vehicle_id DESC LIMIT :limit OFFSET :offset");

        return jdbc.query(sql.toString(), params, (rs, rowNum) -> new AdminGpsRealtimeResponse.Item(
                rs.getLong("vehicle_id"),
                rs.getString("plate_no"),
                rs.getString("vehicle_type"),
                rs.getString("region"),
                rs.getString("gps_status"),
                ControlSupport.getNullableBigDecimal(rs, "latitude"),
                ControlSupport.getNullableBigDecimal(rs, "longitude"),
                ControlSupport.getNullableBigDecimal(rs, "speed_kmh"),
                ControlSupport.toKst(rs, "received_at"),
                rs.getString("route_from"), rs.getString("route_to"), ControlSupport.toKst(rs, "started_at")));
    }

    public Optional<VehicleRealtimeRow> findVehicleRealtimeState(long vehicleId, OffsetDateTime freshThreshold,
            boolean plannedOnly) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("vehicleId", vehicleId)
                .addValue("freshThreshold", freshThreshold, Types.TIMESTAMP_WITH_TIMEZONE)
                .addValue("plannedOnly", plannedOnly);
        String sql = """
                SELECT v.vehicle_id,
                       v.plate_no,
                       v.vehicle_type,
                       v.status AS vehicle_status,
                       f.region,
                       lg.received_at,
                       lg.speed_kmh,
                       lg.latitude,
                       lg.longitude,
                       p.route_from, p.route_to, p.started_at,
                       CASE
                           WHEN lg.received_at IS NULL OR lg.received_at < :freshThreshold THEN 'NO_SIGNAL'
                           WHEN EXISTS (
                               SELECT 1 FROM vehicle_entry ve
                               WHERE ve.vehicle_id = v.vehicle_id
                                 AND ve.violation_type IS NOT NULL
                                 AND ve.review_status IN ('PENDING', 'IN_PROGRESS')
                           ) THEN 'SUSPECTED'
                           WHEN COALESCE(lg.speed_kmh, 0) > 0 THEN 'DRIVING'
                           ELSE 'STOPPED'
                       END AS driving_status,
                       CASE
                           WHEN lg.received_at IS NULL OR lg.received_at < :freshThreshold THEN 'NO_SIGNAL'
                           ELSE 'RECEIVING'
                       END AS gps_status
                FROM vehicle v
                LEFT JOIN facility f ON f.facility_id = v.home_facility_id
                LEFT JOIN driver_travel_plan p ON p.vehicle_id = v.vehicle_id AND p.ended_at IS NULL
                LEFT JOIN LATERAL (
                    SELECT gt.received_at, gt.speed_kmh, gt.latitude, gt.longitude
                    FROM gps_track gt
                    WHERE gt.vehicle_id = v.vehicle_id
                      AND (NOT :plannedOnly OR gt.recorded_at >= p.started_at)
                    ORDER BY gt.recorded_at DESC, gt.track_id DESC
                    LIMIT 1
                ) lg ON TRUE
                WHERE v.vehicle_id = :vehicleId
                  AND (NOT :plannedOnly OR (v.status = 'ACTIVE' AND p.started_at IS NOT NULL))
                """;
        List<VehicleRealtimeRow> rows = jdbc.query(sql, params, (rs, rowNum) -> new VehicleRealtimeRow(
                rs.getLong("vehicle_id"),
                rs.getString("plate_no"),
                rs.getString("vehicle_type"),
                rs.getString("vehicle_status"),
                rs.getString("region"),
                ControlSupport.toKst(rs, "received_at"),
                ControlSupport.getNullableBigDecimal(rs, "speed_kmh"),
                rs.getString("driving_status"),
                rs.getString("gps_status"),
                ControlSupport.getNullableBigDecimal(rs, "latitude"),
                ControlSupport.getNullableBigDecimal(rs, "longitude"), rs.getString("route_from"),
                rs.getString("route_to"), ControlSupport.toKst(rs, "started_at")));
        return rows.stream().findFirst();
    }

    public List<AdminGpsVehicleDetailResponse.SpeedPoint> findSpeedTrend(long vehicleId, OffsetDateTime fromAt,
            OffsetDateTime toAt) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("vehicleId", vehicleId)
                .addValue("fromAt", fromAt, Types.TIMESTAMP_WITH_TIMEZONE)
                .addValue("toAt", toAt, Types.TIMESTAMP_WITH_TIMEZONE);
        String sql = """
                SELECT gt.recorded_at, gt.speed_kmh
                FROM gps_track gt
                WHERE gt.vehicle_id = :vehicleId
                  AND gt.recorded_at >= :fromAt
                  AND gt.recorded_at <= :toAt
                ORDER BY gt.recorded_at ASC, gt.track_id ASC
                """;
        return jdbc.query(sql, params, (rs, rowNum) -> new AdminGpsVehicleDetailResponse.SpeedPoint(
                ControlSupport.toKst(rs, "recorded_at"),
                ControlSupport.getNullableBigDecimal(rs, "speed_kmh")));
    }

    public List<AdminVehicleGpsTracksResponse.Coordinate> findTrackCoordinates(long vehicleId,
            ControlSupport.TimeRange timeRange) {
        MapSqlParameterSource params = new MapSqlParameterSource("vehicleId", vehicleId);
        StringBuilder sql = new StringBuilder("""
                SELECT gt.latitude, gt.longitude, gt.recorded_at, gt.speed_kmh, trip.plan_id
                FROM gps_track gt
                LEFT JOIN LATERAL (
                    SELECT p.plan_id FROM driver_travel_plan p WHERE p.vehicle_id = gt.vehicle_id
                        AND gt.recorded_at >= p.started_at AND (p.ended_at IS NULL OR gt.recorded_at <= p.ended_at)
                    ORDER BY p.started_at DESC, p.plan_id DESC LIMIT 1
                ) trip ON TRUE
                WHERE gt.vehicle_id = :vehicleId AND (NOT gt.trip_scoped OR trip.plan_id IS NOT NULL)
                """);
        if (timeRange.start() != null) {
            sql.append(" AND gt.recorded_at >= :fromAt");
            params.addValue("fromAt", timeRange.start(), Types.TIMESTAMP_WITH_TIMEZONE);
        }
        if (timeRange.end() != null) {
            sql.append(timeRange.endExclusive() ? " AND gt.recorded_at < :toAt" : " AND gt.recorded_at <= :toAt");
            params.addValue("toAt", timeRange.end(), Types.TIMESTAMP_WITH_TIMEZONE);
        }
        sql.append(" ORDER BY gt.recorded_at ASC, gt.track_id ASC LIMIT 10001");

        return jdbc.query(sql.toString(), params, (rs, rowNum) -> new AdminVehicleGpsTracksResponse.Coordinate(
                ControlSupport.getNullableBigDecimal(rs, "latitude"),
                ControlSupport.getNullableBigDecimal(rs, "longitude"),
                ControlSupport.toKst(rs, "recorded_at"),
                ControlSupport.getNullableBigDecimal(rs, "speed_kmh"),
                ControlSupport.getNullableLong(rs, "plan_id"), true));
    }

    public List<AdminVehicleGpsTracksResponse.TripGps> findTripGpsBounds(long vehicleId,
            ControlSupport.TimeRange timeRange) {
        MapSqlParameterSource params = new MapSqlParameterSource("vehicleId", vehicleId);
        if (timeRange.start() != null) {
            params.addValue("fromAt", timeRange.start(), Types.TIMESTAMP_WITH_TIMEZONE);
        }
        if (timeRange.end() != null) {
            params.addValue("toAt", timeRange.end(), Types.TIMESTAMP_WITH_TIMEZONE);
        }
        String startFilter = routeTimeFilter(
                "coalesce(hub_entry.attempted_at, first_gps.recorded_at)", timeRange);
        String endFilter = routeTimeFilter("p.ended_at", timeRange);
        // 운행 종료 시 auto_started가 해제되므로 거점 인식 시각과 운행 시작 시각을 비교한다.
        String sql = """
                SELECT p.plan_id,
                       coalesce(hub_entry.attempted_at, first_gps.recorded_at) AS start_recorded_at,
                       coalesce(hub_entry.latitude, first_gps.latitude) AS start_latitude,
                       coalesce(hub_entry.longitude, first_gps.longitude) AS start_longitude,
                       hub_entry.facility_name AS start_facility_name,
                       p.ended_at AS end_recorded_at,
                       last_gps.latitude AS end_latitude,
                       last_gps.longitude AS end_longitude
                FROM driver_travel_plan p
                LEFT JOIN LATERAL (
                    SELECT ve.attempted_at, f.latitude, f.longitude, f.facility_name
                    FROM vehicle_entry ve
                    JOIN facility f ON f.facility_id = ve.facility_id
                    WHERE ve.entry_id = p.departure_entry_id AND ve.attempted_at = p.started_at
                      AND f.facility_type = 'DISINFECTION_HUB'
                      AND f.latitude IS NOT NULL AND f.longitude IS NOT NULL
                ) hub_entry ON TRUE
                LEFT JOIN LATERAL (
                    SELECT gt.recorded_at, gt.latitude, gt.longitude
                    FROM gps_track gt
                    WHERE gt.vehicle_id = p.vehicle_id
                      AND gt.recorded_at >= p.started_at
                      AND (p.ended_at IS NULL OR gt.recorded_at <= p.ended_at)
                      AND gt.latitude IS NOT NULL AND gt.longitude IS NOT NULL
                    ORDER BY gt.recorded_at ASC, gt.track_id ASC
                    LIMIT 1
                ) first_gps ON TRUE
                LEFT JOIN LATERAL (
                    SELECT gt.recorded_at, gt.latitude, gt.longitude
                    FROM gps_track gt
                    WHERE p.ended_at IS NOT NULL
                      AND gt.vehicle_id = p.vehicle_id
                      AND gt.recorded_at >= p.started_at
                      AND gt.recorded_at <= p.ended_at
                      AND gt.latitude IS NOT NULL AND gt.longitude IS NOT NULL
                    ORDER BY gt.recorded_at DESC, gt.track_id DESC
                    LIMIT 1
                ) last_gps ON TRUE
                WHERE p.vehicle_id = :vehicleId
                  AND (hub_entry.attempted_at IS NOT NULL OR first_gps.recorded_at IS NOT NULL)
                  AND ((1 = 1""" + startFilter + ") OR (last_gps.recorded_at IS NOT NULL" + endFilter + "))"
                + " ORDER BY p.started_at ASC, p.plan_id ASC LIMIT 10001";

        return jdbc.query(sql, params, (rs, rowNum) -> {
            OffsetDateTime startAt = ControlSupport.toKst(rs, "start_recorded_at");
            boolean includeStart = isWithinTimeRange(startAt, timeRange);
            OffsetDateTime endAt = ControlSupport.toKst(rs, "end_recorded_at");
            boolean includeEnd = endAt != null && isWithinTimeRange(endAt, timeRange);
            return new AdminVehicleGpsTracksResponse.TripGps(
                    rs.getLong("plan_id"),
                    includeStart ? startAt : null,
                    includeStart ? ControlSupport.getNullableBigDecimal(rs, "start_latitude") : null,
                    includeStart ? ControlSupport.getNullableBigDecimal(rs, "start_longitude") : null,
                    includeStart ? rs.getString("start_facility_name") : null,
                    includeEnd ? endAt : null,
                    includeEnd ? ControlSupport.getNullableBigDecimal(rs, "end_latitude") : null,
                    includeEnd ? ControlSupport.getNullableBigDecimal(rs, "end_longitude") : null);
        });
    }

    private static boolean isWithinTimeRange(OffsetDateTime time, ControlSupport.TimeRange range) {
        if (time == null) {
            return false;
        }
        if (range.start() != null && time.isBefore(range.start())) {
            return false;
        }
        if (range.end() != null) {
            return range.endExclusive() ? time.isBefore(range.end()) : !time.isAfter(range.end());
        }
        return true;
    }

    public long countRouteVehicles(ControlSupport.TimeRange timeRange, String region, String plateNumber) {
        MapSqlParameterSource params = new MapSqlParameterSource();
        String where = buildRouteVehicleWhere(params, timeRange, region, plateNumber);
        return jdbc.queryForObject("SELECT COUNT(*) FROM vehicle v WHERE " + where, params, Long.class);
    }

    public List<AdminRouteVehicleListResponse.Item> findRouteVehicles(ControlSupport.TimeRange timeRange,
            String region, String plateNumber, long offset, int size) {
        MapSqlParameterSource params = new MapSqlParameterSource().addValue("offset", offset).addValue("size", size);
        String where = buildRouteVehicleWhere(params, timeRange, region, plateNumber);
        String sql = """
                SELECT v.vehicle_id, v.plate_no, v.vehicle_type, v.status, f.region
                FROM vehicle v LEFT JOIN facility f ON f.facility_id = v.home_facility_id WHERE
                """ + where + " ORDER BY v.plate_no, v.vehicle_id LIMIT :size OFFSET :offset";
        return jdbc.query(sql, params, (rs, rowNum) -> new AdminRouteVehicleListResponse.Item(rs.getLong("vehicle_id"),
                rs.getString("plate_no"), rs.getString("vehicle_type"), rs.getString("status"),
                rs.getString("region")));
    }

    public boolean matchesRouteRegion(long vehicleId, ControlSupport.TimeRange timeRange, String region) {
        MapSqlParameterSource params = new MapSqlParameterSource("vehicleId", vehicleId);
        String where = buildRouteVehicleWhere(params, timeRange, region, null);
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM vehicle v WHERE v.vehicle_id = :vehicleId AND " + where,
                params, Long.class);
        return count != null && count > 0;
    }

    private String buildRouteVehicleWhere(MapSqlParameterSource params, ControlSupport.TimeRange timeRange,
            String region, String plateNumber) {
        if (timeRange.start() != null) {
            params.addValue("fromAt", timeRange.start(), Types.TIMESTAMP_WITH_TIMEZONE);
        }
        if (timeRange.end() != null) {
            params.addValue("toAt", timeRange.end(), Types.TIMESTAMP_WITH_TIMEZONE);
        }
        StringBuilder where = new StringBuilder(
                "(EXISTS (SELECT 1 FROM vehicle_entry ve JOIN facility f USING (facility_id)"
                        + " WHERE ve.vehicle_id = v.vehicle_id" + routeTimeFilter("ve.attempted_at", timeRange));
        if (region != null) {
            where.append(" AND f.region ILIKE ANY (ARRAY[:regionPatterns]))");
            params.addValue("regionPatterns", ControlSupport.regionPatterns(region));
        } else {
            where.append(") OR EXISTS (SELECT 1 FROM gps_track gt WHERE gt.vehicle_id = v.vehicle_id ")
                    .append(TRACK_IN_TRIP).append(routeTimeFilter("gt.recorded_at", timeRange)).append(")");
        }
        where.append(")");
        if (plateNumber != null) {
            where.append(" AND v.plate_no ILIKE :platePattern ESCAPE '\\'");
            params.addValue("platePattern", "%" + ControlSupport.escapeLike(plateNumber) + "%");
        }
        return where.toString();
    }

    private String routeTimeFilter(String column, ControlSupport.TimeRange range) {
        String filter = range.start() == null ? "" : " AND " + column + " >= :fromAt";
        if (range.end() != null) {
            filter += " AND " + column + (range.endExclusive() ? " < :toAt" : " <= :toAt");
        }
        return filter;
    }

    public List<RouteEventRow> findRouteEvents(long vehicleId, ControlSupport.TimeRange timeRange, String region) {
        MapSqlParameterSource params = new MapSqlParameterSource("vehicleId", vehicleId);
        StringBuilder sql = new StringBuilder("""
                SELECT ve.entry_id, ve.facility_id,
                       ve.attempted_at,
                       f.facility_type,
                       f.facility_subtype,
                       f.facility_name,
                       f.latitude,
                       f.longitude,
                       ve.judgment,
                       ve.judgment_reason,
                       ve.violation_type, ve.entry_result,
                       coalesce(di.disinfection_id, ve.disinfection_id) AS disinfection_id,
                       coalesce(departure.plan_id, arrival.plan_id, trip.plan_id) AS plan_id,
                       CASE WHEN departure.plan_id IS NOT NULL THEN 'DEPARTURE'
                            WHEN arrival.plan_id IS NOT NULL THEN 'ARRIVAL'
                            WHEN f.facility_type = 'CHECKPOINT' THEN 'PASS' ELSE 'VISIT' END AS event_code,
                       (ve.disinfection_id IS NOT NULL OR di.disinfection_id IS NOT NULL) AS biosecurity_linked
                FROM vehicle_entry ve
                JOIN facility f ON f.facility_id = ve.facility_id
                LEFT JOIN disinfection di ON di.entry_id = ve.entry_id
                LEFT JOIN driver_travel_plan departure ON departure.departure_entry_id = ve.entry_id
                LEFT JOIN driver_travel_plan arrival ON arrival.arrival_entry_id = ve.entry_id
                LEFT JOIN LATERAL (
                    SELECT p.plan_id FROM driver_travel_plan p WHERE p.vehicle_id = ve.vehicle_id
                        AND ve.attempted_at >= p.started_at AND (p.ended_at IS NULL OR ve.attempted_at <= p.ended_at)
                    ORDER BY p.started_at DESC, p.plan_id DESC LIMIT 1
                ) trip ON TRUE
                WHERE ve.vehicle_id = :vehicleId
                """);
        if (timeRange.start() != null) {
            sql.append(" AND ve.attempted_at >= :fromAt");
            params.addValue("fromAt", timeRange.start(), Types.TIMESTAMP_WITH_TIMEZONE);
        }
        if (timeRange.end() != null) {
            sql.append(timeRange.endExclusive() ? " AND ve.attempted_at < :toAt" : " AND ve.attempted_at <= :toAt");
            params.addValue("toAt", timeRange.end(), Types.TIMESTAMP_WITH_TIMEZONE);
        }
        if (region != null) {
            sql.append(" AND f.region ILIKE ANY (ARRAY[:regionPatterns])");
            params.addValue("regionPatterns", ControlSupport.regionPatterns(region));
        }
        sql.append(" ORDER BY ve.attempted_at ASC, ve.entry_id ASC LIMIT 10001");

        return jdbc.query(sql.toString(), params, (rs, rowNum) -> new RouteEventRow(
                rs.getLong("entry_id"),
                rs.getLong("facility_id"),
                ControlSupport.toKst(rs, "attempted_at"),
                rs.getString("facility_type"),
                rs.getString("facility_subtype"),
                rs.getString("facility_name"),
                rs.getString("judgment"),
                rs.getString("judgment_reason"),
                rs.getBoolean("biosecurity_linked"),
                rs.getBigDecimal("latitude"),
                rs.getBigDecimal("longitude"),
                ControlSupport.getNullableLong(rs, "plan_id"),
                rs.getString("event_code"), rs.getString("violation_type"), rs.getString("entry_result"),
                ControlSupport.getNullableLong(rs, "disinfection_id")));
    }

    private void appendBaseFilters(StringBuilder sql, MapSqlParameterSource params, String plateNumber, String region) {
        if (plateNumber != null) {
            sql.append(" AND v.plate_no ILIKE :platePattern ESCAPE '\\'");
            params.addValue("platePattern", "%" + ControlSupport.escapeLike(plateNumber) + "%");
        }
        if (region != null) {
            sql.append(" AND f.region ILIKE ANY (ARRAY[:regionPatterns])");
            params.addValue("regionPatterns", ControlSupport.regionPatterns(region));
        }
    }

    public record RealtimeKpiCounts(
            long totalCount,
            long receivingCount,
            long noSignalCount,
            long drivingCount,
            long stoppedCount,
            long suspectedCount) {
    }

    public record VehicleRealtimeRow(
            long vehicleId,
            String plateNo,
            String vehicleType,
            String vehicleStatus,
            String region,
            OffsetDateTime lastReceivedAt,
            BigDecimal currentSpeedKmh,
            String drivingStatus,
            String gpsStatus,
            BigDecimal latitude,
            BigDecimal longitude, String routeFrom, String routeTo, OffsetDateTime startedAt) {
    }

    public record RouteEventRow(
            long entryId,
            long facilityId,
            OffsetDateTime occurredAt,
            String facilityType,
            String facilitySubtype,
            String facilityName,
            String judgment,
            String judgmentReason,
            boolean biosecurityLinked,
            BigDecimal latitude,
            BigDecimal longitude,
            Long planId,
            String eventCode,
            String violationType,
            String entryResult,
            Long disinfectionId) {
    }
}
