package com.mobility.mseok.domain.control.repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.mobility.mseok.domain.control.dto.GpsTrackIngestResponse;
import com.mobility.mseok.domain.control.support.ControlSupport;

import lombok.RequiredArgsConstructor;

@Repository
@RequiredArgsConstructor
public class GpsTrackIngestRepository {

    private final JdbcClient jdbc;

    public String lockVehicleStatus(long vehicleId) {
        return jdbc.sql("SELECT status FROM vehicle WHERE vehicle_id = :vehicleId FOR UPDATE")
                .param("vehicleId", vehicleId).query(String.class).optional()
                .orElseThrow(() -> ControlSupport.notFound("차량을 찾을 수 없습니다."));
    }

    public boolean hasActivePlan(long vehicleId, OffsetDateTime recordedAt) {
        return jdbc.sql("""
                SELECT EXISTS(SELECT 1 FROM driver_travel_plan WHERE vehicle_id = :vehicleId
                    AND ended_at IS NULL AND started_at <= :recordedAt)
                """).param("vehicleId", vehicleId).param("recordedAt", recordedAt).query(Boolean.class).single();
    }

    public Optional<GpsTrackIngestResponse> findSameReading(Map<String, Object> params) {
        return jdbc.sql("""
                SELECT track_id, vehicle_id, latitude, longitude, recorded_at, received_at, speed_kmh, source
                FROM gps_track
                WHERE vehicle_id = :vehicleId AND recorded_at = :recordedAt
                    AND latitude = :latitude AND longitude = :longitude AND source = 'DEVICE'
                ORDER BY track_id LIMIT 1
                """).params(params).query(GpsTrackIngestRepository::mapReading).optional();
    }

    public GpsTrackIngestResponse insert(Map<String, Object> params, BigDecimal speedKmh) {
        return jdbc.sql("""
                INSERT INTO gps_track (vehicle_id, latitude, longitude, recorded_at, received_at, speed_kmh, source,
                    trip_scoped)
                VALUES (:vehicleId, :latitude, :longitude, :recordedAt, :receivedAt, :speedKmh, 'DEVICE', TRUE)
                RETURNING track_id, vehicle_id, latitude, longitude, recorded_at, received_at, speed_kmh, source
                """).params(params).param("speedKmh", speedKmh, Types.NUMERIC)
                .query(GpsTrackIngestRepository::mapReading).single();
    }

    public GpsTrackIngestResponse fillMissingSpeed(long trackId, BigDecimal speedKmh) {
        return jdbc.sql("""
                UPDATE gps_track SET speed_kmh = :speedKmh WHERE track_id = :trackId AND speed_kmh IS NULL
                RETURNING track_id, vehicle_id, latitude, longitude, recorded_at, received_at, speed_kmh, source
                """).param("trackId", trackId).param("speedKmh", speedKmh)
                .query(GpsTrackIngestRepository::mapReading).single();
    }

    private static GpsTrackIngestResponse mapReading(ResultSet rs, int index) throws SQLException {
        return new GpsTrackIngestResponse(rs.getLong("track_id"), rs.getLong("vehicle_id"),
                rs.getBigDecimal("latitude"), rs.getBigDecimal("longitude"),
                ControlSupport.toKst(rs, "recorded_at"), ControlSupport.toKst(rs, "received_at"),
                rs.getBigDecimal("speed_kmh"),
                rs.getString("source"));
    }
}
