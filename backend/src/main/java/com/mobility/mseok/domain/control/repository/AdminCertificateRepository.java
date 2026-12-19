package com.mobility.mseok.domain.control.repository;

import java.sql.Types;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import com.mobility.mseok.domain.control.support.ControlSupport;

import lombok.RequiredArgsConstructor;

/**
 * 관할 소독필증 상세 조회 저장소(ADM-12).
 * 미발급 소독 행(certificate_no IS NULL)은 소독필증 조회 대상에서 제외한다.
 */
@Repository
@RequiredArgsConstructor
public class AdminCertificateRepository {

    private final NamedParameterJdbcTemplate jdbc;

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
