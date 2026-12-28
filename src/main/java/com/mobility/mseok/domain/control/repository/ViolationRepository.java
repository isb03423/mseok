package com.mobility.mseok.domain.control.repository;

import java.sql.Types;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import com.mobility.mseok.domain.control.dto.ViolationDetailResponse;
import com.mobility.mseok.domain.control.dto.ViolationListResponse;
import com.mobility.mseok.domain.control.support.ControlSupport;

import lombok.RequiredArgsConstructor;

/**
 * 방역 미이행 탐지·조치 조회 및 상태 변경 저장소(COM-01~03).
 */
@Repository
@RequiredArgsConstructor
public class ViolationRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public long countViolations(Long facilityId, ControlSupport.TimeRange timeRange, String violationType,
            String reviewStatus, String plateNumber) {
        MapSqlParameterSource params = new MapSqlParameterSource();
        String where = buildViolationWhere(params, facilityId, timeRange, violationType, reviewStatus, plateNumber);
        String sql = "SELECT COUNT(*) FROM vehicle_entry ve " + VisitRepository.RECOGNITION_JOIN + where;
        Long count = jdbc.queryForObject(sql, params, Long.class);
        return count == null ? 0L : count;
    }

    public List<ViolationListResponse.Item> findViolations(Long facilityId, ControlSupport.TimeRange timeRange,
            String violationType, String reviewStatus, String plateNumber, long offset, int size) {
        MapSqlParameterSource params = new MapSqlParameterSource();
        String where = buildViolationWhere(params, facilityId, timeRange, violationType, reviewStatus, plateNumber);
        params.addValue("limit", size);
        params.addValue("offset", offset);

        String sql = """
                SELECT ve.entry_id,
                       ve.violation_detected_at,
                       COALESCE(pr.corrected_plate, ve.plate_no, pr.recognized_plate) AS plate_no,
                       COALESCE(v.vehicle_type, di.vehicle_type) AS vehicle_type,
                       ve.violation_type,
                       CASE WHEN ve.violation_type = 'NO_RECORD' THEN 'UNFULFILLED' ELSE 'NEEDS_CHECK' END AS judgment,
                       ve.review_status,
                       ve.review_result
                FROM vehicle_entry ve
                """ + VisitRepository.RECOGNITION_JOIN + """
                LEFT JOIN vehicle v ON v.vehicle_id = ve.vehicle_id
                LEFT JOIN disinfection di ON di.entry_id = ve.entry_id
                """ + where + """
                 ORDER BY ve.violation_detected_at DESC, ve.entry_id DESC
                LIMIT :limit OFFSET :offset
                """;

        return jdbc.query(sql, params, (rs, rowNum) -> new ViolationListResponse.Item(
                rs.getLong("entry_id"),
                ControlSupport.toKst(rs, "violation_detected_at"),
                rs.getString("plate_no"),
                rs.getString("vehicle_type"),
                rs.getString("violation_type"),
                rs.getString("judgment"),
                rs.getString("review_status"),
                rs.getString("review_result")));
    }

    public Optional<ViolationHeader> findViolationHeader(long violationId) {
        String sql = """
                SELECT ve.entry_id,
                       ve.facility_id,
                       f.facility_name,
                       f.facility_type,
                       ve.vehicle_id,
                       COALESCE(pr.corrected_plate, ve.plate_no) AS plate_no,
                       COALESCE(pr.corrected_plate, ve.plate_no, pr.recognized_plate) AS display_plate_no,
                       ve.violation_detected_at,
                       ve.judgment,
                       ve.judgment_reason,
                       ve.violation_type,
                       ve.gate_command,
                       ve.entry_result,
                       ve.review_status,
                       ve.review_result,
                       ve.review_note,
                       COALESCE(v.vehicle_type, di.vehicle_type) AS vehicle_type,
                       (v.vehicle_id IS NOT NULL AND v.status = 'ACTIVE') AS is_registered
                FROM vehicle_entry ve
                JOIN plate_recognition pr ON pr.recognition_id = ve.recognition_id
                JOIN facility f ON f.facility_id = ve.facility_id
                LEFT JOIN vehicle v ON v.vehicle_id = ve.vehicle_id
                LEFT JOIN disinfection di ON di.entry_id = ve.entry_id
                WHERE ve.entry_id = :violationId
                  AND ve.violation_type IS NOT NULL
                """;
        List<ViolationHeader> rows = jdbc.query(sql, new MapSqlParameterSource("violationId", violationId),
                (rs, rowNum) -> new ViolationHeader(
                        rs.getLong("entry_id"),
                        rs.getLong("facility_id"),
                        rs.getString("facility_name"),
                        rs.getString("facility_type"),
                        ControlSupport.getNullableLong(rs, "vehicle_id"),
                        rs.getString("plate_no"),
                        rs.getString("display_plate_no"),
                        ControlSupport.toKst(rs, "violation_detected_at"),
                        rs.getString("judgment"),
                        rs.getString("judgment_reason"),
                        rs.getString("violation_type"),
                        rs.getString("gate_command"),
                        rs.getString("entry_result"),
                        rs.getString("review_status"),
                        rs.getString("review_result"),
                        rs.getString("review_note"),
                        rs.getString("vehicle_type"),
                        rs.getBoolean("is_registered")));
        return rows.stream().findFirst();
    }

    public Optional<LatestDisinfectionInfo> findLatestDisinfection(Long vehicleId, String plateNo, Long facilityId) {
        if (vehicleId == null && plateNo == null) {
            return Optional.empty();
        }
        MapSqlParameterSource params = new MapSqlParameterSource();
        StringBuilder where = new StringBuilder("WHERE ");
        if (vehicleId != null && plateNo != null) {
            where.append("(d.vehicle_id = :vehicleId OR d.plate_no = :plateNo)");
            params.addValue("vehicleId", vehicleId);
            params.addValue("plateNo", plateNo);
        } else if (vehicleId != null) {
            where.append("d.vehicle_id = :vehicleId");
            params.addValue("vehicleId", vehicleId);
        } else {
            where.append("d.plate_no = :plateNo");
            params.addValue("plateNo", plateNo);
        }

        if (facilityId != null) {
            where.append(" AND d.facility_id = :scopeFacility");
            params.addValue("scopeFacility", facilityId);
        }
        String sql = """
                SELECT d.completed_at, d.valid_until, d.certificate_no
                FROM disinfection d
                """ + where + """
                 ORDER BY d.completed_at DESC, d.disinfection_id DESC
                LIMIT 1
                """;
        List<LatestDisinfectionInfo> rows = jdbc.query(sql, params, (rs, rowNum) -> new LatestDisinfectionInfo(
                ControlSupport.toKst(rs, "completed_at"),
                ControlSupport.toKst(rs, "valid_until"),
                rs.getString("certificate_no")));
        return rows.stream().findFirst();
    }

    public Optional<String> findLatestIssuedCertificateStatus(Long vehicleId, String plateNo,
            Long facilityId, OffsetDateTime now) {
        if (vehicleId == null && plateNo == null) {
            return Optional.empty();
        }
        MapSqlParameterSource params = new MapSqlParameterSource();
        StringBuilder where = new StringBuilder("WHERE d.certificate_no IS NOT NULL AND ");
        if (vehicleId != null && plateNo != null) {
            where.append("(d.vehicle_id = :vehicleId OR d.plate_no = :plateNo)");
            params.addValue("vehicleId", vehicleId);
            params.addValue("plateNo", plateNo);
        } else if (vehicleId != null) {
            where.append("d.vehicle_id = :vehicleId");
            params.addValue("vehicleId", vehicleId);
        } else {
            where.append("d.plate_no = :plateNo");
            params.addValue("plateNo", plateNo);
        }

        if (facilityId != null) {
            where.append(" AND d.facility_id = :scopeFacility");
            params.addValue("scopeFacility", facilityId);
        }
        String sql = """
                SELECT CASE WHEN d.used_at IS NOT NULL THEN 'USED'
                            WHEN d.valid_until > :now THEN 'VALID' ELSE 'EXPIRED' END
                FROM disinfection d
                """ + where + """
                 ORDER BY d.certificate_at DESC, d.disinfection_id DESC
                LIMIT 1
                """;
        params.addValue("now", now);
        return jdbc.queryForList(sql, params, String.class).stream().findFirst();
    }

    public List<ViolationDetailResponse.ActionItem> findActions(long violationId) {
        String sql = """
                SELECT va.action_id,
                       va.acted_at,
                       va.action_type,
                       va.note,
                       ua.user_name AS actor_name
                FROM violation_action va
                JOIN user_account ua ON ua.user_id = va.actor_id
                WHERE va.entry_id = :violationId
                ORDER BY va.acted_at DESC, va.action_id DESC
                """;
        return jdbc.query(sql, new MapSqlParameterSource("violationId", violationId),
                (rs, rowNum) -> new ViolationDetailResponse.ActionItem(
                        rs.getLong("action_id"),
                        ControlSupport.toKst(rs, "acted_at"),
                        rs.getString("action_type"),
                        rs.getString("note"),
                        rs.getString("actor_name")));
    }

    /**
     * 상태 전이 경쟁 조건을 방지하기 위해 대상 vehicle_entry 행에 배타 잠금을 건다.
     */
    public Optional<LockedViolation> lockViolationForUpdate(long violationId) {
        String sql = """
                SELECT entry_id, facility_id, judgment, review_status
                FROM vehicle_entry
                WHERE entry_id = :violationId
                  AND violation_type IS NOT NULL
                FOR UPDATE
                """;
        List<LockedViolation> rows = jdbc.query(sql, new MapSqlParameterSource("violationId", violationId),
                (rs, rowNum) -> new LockedViolation(
                        rs.getLong("entry_id"),
                        rs.getLong("facility_id"),
                        rs.getString("judgment"),
                        rs.getString("review_status")));
        return rows.stream().findFirst();
    }

    public void updateReviewState(long violationId, String reviewStatus, long actorId, OffsetDateTime actedAt,
            String reviewResult, String note) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("violationId", violationId)
                .addValue("reviewStatus", reviewStatus)
                .addValue("actorId", actorId)
                .addValue("actedAt", actedAt, Types.TIMESTAMP_WITH_TIMEZONE)
                .addValue("reviewResult", reviewResult, Types.VARCHAR)
                .addValue("note", note, Types.VARCHAR);

        String sql = """
                UPDATE vehicle_entry
                SET review_status = :reviewStatus,
                    reviewed_by = :actorId,
                    reviewed_at = :actedAt,
                    review_result = :reviewResult,
                    review_note = :note
                WHERE entry_id = :violationId
                """;
        jdbc.update(sql, params);
    }

    public long insertAction(long violationId, OffsetDateTime actedAt, long actorId, String actionType, String note,
            String reviewStatus, String reviewResult) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("entryId", violationId)
                .addValue("actedAt", actedAt, Types.TIMESTAMP_WITH_TIMEZONE)
                .addValue("actorId", actorId)
                .addValue("actionType", actionType)
                .addValue("note", note, Types.VARCHAR)
                .addValue("reviewStatus", reviewStatus)
                .addValue("reviewResult", reviewResult, Types.VARCHAR);

        String sql = """
                INSERT INTO violation_action (
                    entry_id, acted_at, actor_id, action_type, note, review_status, review_result
                )
                VALUES (
                    :entryId, :actedAt, :actorId, :actionType, :note, :reviewStatus, :reviewResult
                )
                RETURNING action_id
                """;
        Long actionId = jdbc.queryForObject(sql, params, Long.class);
        if (actionId == null) {
            throw new IllegalStateException("조치 이력 식별자 생성에 실패했습니다.");
        }
        return actionId;
    }

    public String findUserName(long userId) {
        String sql = "SELECT user_name FROM user_account WHERE user_id = :userId";
        List<String> rows = jdbc.query(sql, new MapSqlParameterSource("userId", userId),
                (rs, rowNum) -> rs.getString("user_name"));
        return rows.stream().findFirst().orElse("");
    }

    private String buildViolationWhere(MapSqlParameterSource params, Long facilityId,
            ControlSupport.TimeRange timeRange, String violationType, String reviewStatus, String plateNumber) {
        StringBuilder where = new StringBuilder(
                "WHERE ve.violation_type IS NOT NULL");
        if (facilityId != null) {
            where.append(" AND ve.facility_id = :facilityId");
            params.addValue("facilityId", facilityId);
        }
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
        if (violationType != null) {
            where.append(" AND ve.violation_type = :violationType");
            params.addValue("violationType", violationType);
        }
        if (reviewStatus != null) {
            where.append(" AND ve.review_status = :reviewStatus");
            params.addValue("reviewStatus", reviewStatus);
        }
        if (plateNumber != null) {
            where.append(" AND COALESCE(pr.corrected_plate, ve.plate_no, pr.recognized_plate)"
                    + " ILIKE :platePattern ESCAPE '\\'");
            params.addValue("platePattern", "%" + ControlSupport.escapeLike(plateNumber) + "%");
        }
        return where.toString();
    }

    public record ViolationHeader(
            long entryId,
            long facilityId,
            String facilityName,
            String facilityType,
            Long vehicleId,
            String plateNo,
            String displayPlateNo,
            OffsetDateTime attemptedAt,
            String judgment,
            String judgmentReason,
            String violationType,
            String gateCommand,
            String entryResult,
            String reviewStatus,
            String reviewResult,
            String reviewNote,
            String vehicleType,
            boolean registered) {
    }

    public record LatestDisinfectionInfo(
            OffsetDateTime completedAt,
            OffsetDateTime validUntil,
            String certificateNo) {
    }

    public record LockedViolation(
            long entryId,
            long facilityId,
            String judgment,
            String reviewStatus) {
    }
}
