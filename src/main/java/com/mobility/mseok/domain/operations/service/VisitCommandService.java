
package com.mobility.mseok.domain.operations.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.Map;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mobility.mseok.domain.control.dto.NotificationListResponse;
import com.mobility.mseok.domain.control.service.NotificationCreatedEvent;
import com.mobility.mseok.domain.control.support.ControlClock;
import com.mobility.mseok.domain.control.support.NotificationAudience;
import com.mobility.mseok.domain.operations.dto.OperationRequests.GateResult;
import com.mobility.mseok.domain.operations.dto.OperationRequests.PlateEvent;
import com.mobility.mseok.domain.operations.dto.OperationRequests.VisitCreate;
import com.mobility.mseok.domain.operations.dto.OperationRequests.VisitUpdate;
import com.mobility.mseok.domain.operations.repository.OperationRepository;
import com.mobility.mseok.domain.operations.service.EntryJudgment.Disinfection;
import com.mobility.mseok.domain.vehicle.PlateNumberNormalizer;
import com.mobility.mseok.global.exception.BusinessException;
import com.mobility.mseok.global.exception.ErrorCode;
import com.mobility.mseok.global.security.FacilityAccess.Scope;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class VisitCommandService {

    private static final String EVENT_RESPONSE = """
            SELECT r.recognition_id AS "eventId", e.entry_id AS "entryId", e.judgment,
                e.judgment_reason AS "judgmentReason", e.gate_command AS "gateCommand"
            FROM plate_recognition r
            JOIN vehicle_entry e ON e.recognition_id = coalesce(r.duplicate_of_id, r.recognition_id)
            WHERE r.recognition_id = :id
            """;

    private static final String VISIT_RESPONSE = """
            SELECT e.entry_id AS "visitId", e.plate_no AS "plateNumber", e.vehicle_id IS NOT NULL AS registered,
                d.driver_name AS "driverName", d.driver_phone AS "driverPhone", d.vehicle_type AS "vehicleType",
                d.species_or_cargo AS "speciesOrCargo", d.disinfected_at AS "disinfectedAt",
                d.route_from AS "routeFrom", d.route_to AS "routeTo", d.disinfection_note AS "disinfectionNote",
                d.disinfection_zone_type AS "disinfectionZoneType", d.region_name AS "regionName"
            FROM vehicle_entry e JOIN visit_disinfection_draft d USING (entry_id) WHERE e.entry_id = :id
            """;

    private final OperationRepository db;
    private final Clock clock;
    private final ApplicationEventPublisher eventPublisher;

    @Transactional
    public Map<String, Object> ingest(PlateEvent event) {
        db.lockFacility(event.facilityId());
        Long replay = db.optional("""
                SELECT recognition_id FROM plate_recognition WHERE facility_id = :facility AND event_key = :key
                """, Map.of("facility", event.facilityId(), "key", event.eventKey()), (rs, i) -> rs.getLong(1));
        if (replay != null) {
            return db.one(EVENT_RESPONSE, Map.of("id", replay));
        }

        String plate = event.plateNumber() == null
                ? null
                : PlateNumberNormalizer.normalizeAndValidate(event.plateNumber());
        String result = event.recognitionResult().name();
        if ("SUCCESS".equals(result) && (plate == null || event.confidence() == null)) {
            throw new BusinessException(ErrorCode.INVALID_INPUT, "인식 성공 이벤트에는 번호판과 신뢰도가 필요합니다.");
        }
        OffsetDateTime at = event.detectedAt();
        if (at.isAfter(OffsetDateTime.now(clock))) {
            throw new BusinessException(ErrorCode.INVALID_INPUT, "미래의 인식 시각을 등록할 수 없습니다.");
        }
        Policy policy = policyAt(at);
        if ("SUCCESS".equals(result) && event.confidence().compareTo(policy.confidence()) < 0) {
            result = "LOW_CONFIDENCE";
        }
        String eligiblePlate = "SUCCESS".equals(result) ? plate : null;
        Long duplicate = duplicate(event.facilityId(), eligiblePlate, at, policy.duplicateSeconds());
        long recognitionId = insertRecognition(event.facilityId(), event.cameraCode(), at, plate, event.confidence(),
                result, event.imagePath(), event.eventKey(), duplicate);
        if (duplicate == null) {
            insertEntry(recognitionId, event.facilityId(), eligiblePlate, at, policy);
        }
        return db.one(EVENT_RESPONSE, Map.of("id", recognitionId));
    }

    @Transactional
    public Map<String, Object> recordGate(long eventId, GateResult result) {
        Map<String, Object> entry = db.one("""
                SELECT e.entry_id, e.attempted_at, e.gate_command, e.entry_result, e.entry_result_at
                FROM vehicle_entry e JOIN plate_recognition r
                    ON e.recognition_id = coalesce(r.duplicate_of_id, r.recognition_id)
                WHERE r.recognition_id = :event FOR UPDATE OF e
                """, Map.of("event", eventId));
        long id = (Long) entry.get("entry_id");
        String actual = result.entryResult().name();
        String expectedCommand = (String) entry.get("gate_command");
        OffsetDateTime occurredAt = result.occurredAt().truncatedTo(ChronoUnit.MICROS);
        if (occurredAt.isBefore((OffsetDateTime) entry.get("attempted_at"))) {
            throw new BusinessException(ErrorCode.INVALID_INPUT, "출입 결과 시각이 방문 시각보다 앞설 수 없습니다.");
        }
        OffsetDateTime previous = (OffsetDateTime) entry.get("entry_result_at");
        if (previous != null && (!previous.isEqual(occurredAt) || !actual.equals(entry.get("entry_result")))) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "이 출입 건에는 이미 결과가 기록되었습니다.");
        }
        if (previous == null) {
            db.update("""
                    UPDATE vehicle_entry SET entry_result = :actual, entry_result_at = :at,
                        reported_gate_command = :reported WHERE entry_id = :id
                    """, Map.of("actual", actual, "at", occurredAt, "id", id, "reported", result.gateCommand().name()));
        } else {
            String reported = (String) db.one("SELECT reported_gate_command FROM vehicle_entry WHERE entry_id = :id",
                    Map.of("id", id)).get("reported_gate_command");
            if (!result.gateCommand().name().equals(reported)) {
                throw new BusinessException(ErrorCode.STATE_CONFLICT, "다른 차단기 결과가 이미 기록되었습니다.");
            }
        }
        boolean mismatch = !result.gateCommand().name().equals(expectedCommand)
                || ("OPEN".equals(expectedCommand) && "NOT_ENTERED".equals(actual))
                || ("HOLD".equals(expectedCommand) && "ENTERED".equals(actual));
        return Map.of("entryId", id, "eventId", eventId, "entryResult", actual, "mismatchDetected", mismatch);
    }

    @Transactional
    public Map<String, Object> create(Scope actor, VisitCreate request) {
        long facility = actor.restrict(request.facilityId());
        db.lockFacility(facility);
        String plate = PlateNumberNormalizer.normalizeAndValidate(request.plateNumber());
        OffsetDateTime now = OffsetDateTime.now(clock);
        long entry;
        if (request.recognitionId() == null) {
            long recognition = insertRecognition(facility, null, now, null, null, "FAIL", null, null, null);
            correctRecognition(recognition, actor.userId(), plate, now);
            entry = insertEntry(recognition, facility, plate, now, policyAt(now));
        } else {
            Map<String, Object> recognition = db.one("""
                    SELECT r.recognition_id, r.recognized_at FROM plate_recognition r
                    WHERE r.recognition_id = :id AND r.facility_id = :facility AND r.duplicate_of_id IS NULL
                    FOR UPDATE OF r
                    """, Map.of("id", request.recognitionId(), "facility", facility));
            OffsetDateTime attempt = (OffsetDateTime) recognition.get("recognized_at");
            Long existing = db.optional("SELECT entry_id FROM vehicle_entry WHERE recognition_id = :id",
                    Map.of("id", request.recognitionId()), (rs, index) -> rs.getLong(1));
            if (existing == null) {
                correctRecognition(request.recognitionId(), actor.userId(), plate, now);
                entry = insertEntry(request.recognitionId(), facility, plate, attempt, policyAt(attempt));
            } else {
                Map<String, Object> state = lockVisit(actor, existing);
                if (db.count("SELECT count(*) FROM visit_disinfection_draft WHERE entry_id = :id",
                        Map.of("id", existing)) > 0) {
                    throw new BusinessException(ErrorCode.STATE_CONFLICT, "이미 방문 초안이 있습니다.");
                }
                applyCorrection(state, actor, plate);
                entry = existing;
            }
        }
        PlannedRoute plan = plannedRouteAtVisit(entry);
        Map<String, Object> params = fields(entry, request.driverName(), request.driverPhone(),
                request.speciesOrCargo(),
                request.routeFrom() == null ? plan.from() : request.routeFrom(),
                request.routeTo() == null ? plan.to() : request.routeTo(),
                request.disinfectionNote(), request.disinfectionZoneType(),
                request.regionName());
        params.put("disinfectedAt", request.disinfectedAt());
        params.put("vehicleType", request.vehicleType() == null ? null : request.vehicleType().name());
        db.update(
                """
                        INSERT INTO visit_disinfection_draft
                            (entry_id, driver_name, driver_phone, vehicle_type, species_or_cargo, disinfected_at,
                             route_from, route_to, disinfection_note, disinfection_zone_type, region_name)
                        VALUES (:id, :name, :phone, coalesce(:vehicleType,
                            (SELECT v.vehicle_type FROM vehicle_entry e JOIN vehicle v USING(vehicle_id)
                                WHERE e.entry_id = :id)),
                            :species, :disinfectedAt, :routeFrom, :routeTo, :note, :zone, :region)
                        """,
                params);
        return visitResponse(entry);
    }

    @Transactional
    public Map<String, Object> update(Scope actor, long id, VisitUpdate request) {
        Map<String, Object> state = lockVisit(actor, id);
        if (db.count("""
                SELECT count(*) FROM visit_disinfection_draft WHERE entry_id = :id AND issued_disinfection_id IS NULL
                """, Map.of("id", id)) == 0) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "수정할 수 있는 방문 초안이 없습니다.");
        }
        boolean plateChanged = false;
        if (request.plateNumber() != null) {
            String normalizedPlate = PlateNumberNormalizer.normalizeAndValidate(request.plateNumber());
            plateChanged = !normalizedPlate.equals(state.get("plate_no"));
            applyCorrection(state, actor, normalizedPlate);
        }
        PlannedRoute plan = plateChanged ? plannedRouteAtVisit(id) : new PlannedRoute(null, null);
        Map<String, Object> params = fields(id, request.driverName(), request.driverPhone(), request.speciesOrCargo(),
                request.routeFrom() == null ? plan.from() : request.routeFrom(),
                request.routeTo() == null ? plan.to() : request.routeTo(),
                request.disinfectionNote(), request.disinfectionZoneType(),
                request.regionName());
        params.put("plateChanged", plateChanged);
        db.update(
                """
                        UPDATE visit_disinfection_draft SET driver_name = coalesce(:name, driver_name),
                            driver_phone = coalesce(:phone, driver_phone),
                            vehicle_type = CASE WHEN :plateChanged THEN (
                                SELECT v.vehicle_type FROM vehicle_entry e
                                LEFT JOIN vehicle v USING (vehicle_id) WHERE e.entry_id = :id)
                                ELSE vehicle_type END,
                            species_or_cargo = coalesce(:species, species_or_cargo),
                            route_from = CASE WHEN :plateChanged THEN :routeFrom
                                ELSE coalesce(:routeFrom, route_from) END,
                            route_to = CASE WHEN :plateChanged THEN :routeTo ELSE coalesce(:routeTo, route_to) END,
                            disinfection_note = coalesce(:note, disinfection_note),
                            disinfection_zone_type = coalesce(:zone, disinfection_zone_type), region_name =
                                coalesce(:region, region_name)
                        WHERE entry_id = :id
                        """,
                params);
        return visitResponse(id);
    }

    public Map<String, Object> lockVisit(Scope actor, long id) {
        Map<String, Object> params = new HashMap<>();
        params.put("id", id);
        params.put("facility", actor.facilityId());
        return db.one("""
                SELECT * FROM vehicle_entry WHERE entry_id = :id AND facility_id = coalesce(:facility, facility_id)
                FOR UPDATE
                """, params);
    }

    Policy policyAt(OffsetDateTime at) {
        Policy policy = db.optional("""
                SELECT policy_id, disinfect_valid_hours, redisinfect_window_hours, min_confidence, duplicate_window_sec
                FROM judgment_policy WHERE effective_from <= :at AND coalesce(effective_to, 'infinity') > :at
                ORDER BY effective_from DESC, policy_id DESC LIMIT 1
                """, Map.of("at", at), (rs, i) -> new Policy(rs.getLong(1), rs.getInt(2), rs.getInt(3),
                rs.getBigDecimal(4), rs.getInt(5)));
        if (policy == null) {
            throw new BusinessException(ErrorCode.POLICY_UNAVAILABLE);
        }
        return policy;
    }

    private long insertRecognition(long facility, String camera, OffsetDateTime at, String plate, BigDecimal confidence,
            String result, String image, String key, Long duplicate) {
        Map<String, Object> params = new HashMap<>();
        params.put("facility", facility);
        params.put("camera", camera);
        params.put("at", at);
        params.put("plate", plate);
        params.put("confidence", confidence);
        params.put("result", result);
        params.put("image", image);
        params.put("key", key);
        params.put("duplicate", duplicate);
        return (Long) db.one("""
                INSERT INTO plate_recognition (facility_id, camera_code, recognized_at, recognized_plate, confidence,
                    result, image_path, event_key, duplicate_of_id)
                VALUES (:facility, :camera, :at, :plate, :confidence, :result, :image, :key, :duplicate)
                RETURNING recognition_id
                """, params).get("recognition_id");
    }

    private Long duplicate(long facility, String plate, OffsetDateTime at, int seconds) {
        if (plate == null || seconds == 0) {
            return null;
        }
        return db.optional("""
                SELECT r.recognition_id FROM plate_recognition r JOIN vehicle_entry e USING (recognition_id)
                WHERE r.facility_id = :facility AND r.recognized_plate = :plate AND e.plate_no = :plate
                    AND r.duplicate_of_id IS NULL AND r.result = 'SUCCESS' AND r.recognized_at BETWEEN :from AND :at
                ORDER BY r.recognized_at DESC, r.recognition_id DESC LIMIT 1
                """, Map.of("facility", facility, "plate", plate, "from", at.minusSeconds(seconds), "at", at),
                (rs, i) -> rs.getLong(1));
    }

    private long insertEntry(long recognition, long facility, String plate, OffsetDateTime at, Policy policy) {
        String facilityType = facilityType(facility);
        Map<String, Object> params = judgmentParams(facility, facilityType, plate, at, policy);
        params.put("recognition", recognition);
        params.put("facility", facility);
        params.put("at", at);
        long id = (Long) db.one("""
                INSERT INTO vehicle_entry (recognition_id, facility_id, vehicle_id, risk_entry_id, plate_no,
                    attempted_at, judgment, judgment_reason, disinfection_id, judged_at, policy_id,
                    gate_command, review_status)
                VALUES (:recognition, :facility, :vehicle, :risk, :plate, :at, :judgment, :reason,
                    :disinfection, :judgedAt, :policy, :command, :reviewStatus)
                RETURNING entry_id
                """, params).get("entry_id");
        notifyViolation(id, facility, facilityType, (String) params.get("reason"));
        return id;
    }

    private String facilityType(long facility) {
        return (String) db.one("SELECT facility_type FROM facility WHERE facility_id = :id",
                Map.of("id", facility)).get("facility_type");
    }

    private void notifyViolation(long id, long facility, String facilityType, String reason) {
        NotificationAudience audience;
        String title;
        String message;
        if ("UNREGISTERED".equals(reason)) {
            audience = NotificationAudience.FACILITY;
            title = "미등록 차량 감지";
            message = "차량 등록 여부를 확인해 주세요.";
        } else if (isCheckpoint(facilityType)) {
            audience = NotificationAudience.CONTROL;
            switch (reason) {
                case "NO_RECORD" -> {
                    title = "소독 이력 없음";
                    message = "통제시설에서 소독 이력이 없는 차량이 확인되었습니다.";
                }
                case "EXPIRED" -> {
                    title = "소독필증 유효기간 만료";
                    message = "통제시설에서 소독필증이 만료된 차량이 확인되었습니다.";
                }
                case "NO_REDISINFECT_AFTER_RISK" -> {
                    title = "위험시설 방문 후 재소독 미이행";
                    message = "재소독 이력 없이 다른 통제시설을 방문한 차량을 확인해 주세요.";
                }
                default -> {
                    return;
                }
            }
        } else {
            return;
        }
        OffsetDateTime now = OffsetDateTime.now(clock).withOffsetSameInstant(ControlClock.KST_OFFSET);
        long notificationId = ((Number) db.one(
                """
                        INSERT INTO notification (facility_id, category, severity, title, message,
                            target_type, target_id, created_at, audience)
                        VALUES (:facility, 'VIOLATION', 'WARNING', :title, :message,
                            'VIOLATION', :id, :now, :audience)
                        RETURNING notification_id
                        """,
                Map.of("facility", facility, "title", title, "message", message, "id", id, "now", now,
                        "audience", audience.name()))
                .get("notification_id")).longValue();
        eventPublisher.publishEvent(new NotificationCreatedEvent(
                facility,
                new NotificationListResponse.Item(
                        notificationId, "VIOLATION", "WARNING", title, message, "VIOLATION", id, false, now),
                audience));
    }

    private boolean isCheckpoint(String facilityType) {
        return "CHECKPOINT".equals(facilityType) || "LIVESTOCK_FACILITY".equals(facilityType);
    }

    private Map<String, Object> judgmentParams(long facility, String facilityType, String plate, OffsetDateTime at,
            Policy policy) {
        Long vehicle = plate == null ? null : db.optional("""
                SELECT vehicle_id FROM vehicle WHERE plate_no = :plate AND status = 'ACTIVE' AND registered_at <= :at
                """, Map.of("plate", plate, "at", at), (rs, i) -> rs.getLong(1));
        Disinfection last = vehicle == null
                ? null
                : db.optional("""
                        SELECT disinfection_id, completed_at, valid_until FROM disinfection
                        WHERE plate_no = :plate AND completed_at <= :at
                        ORDER BY completed_at DESC, disinfection_id DESC LIMIT 1
                        """, Map.of("plate", plate, "at", at), (rs, i) -> new Disinfection(rs.getLong(1),
                        rs.getObject(2, OffsetDateTime.class), rs.getObject(3, OffsetDateTime.class)));
        Risk risk = vehicle == null
                ? null
                : db.optional(
                        """
                                SELECT entry_id, entry_result_at
                                FROM vehicle_entry e JOIN facility f USING (facility_id)
                                WHERE e.vehicle_id = :vehicle AND e.entry_result = 'ENTERED' AND
                                    e.entry_result_at <= :at
                                    AND ((:checkpoint AND e.facility_id <> :facility
                                        AND f.facility_type IN ('CHECKPOINT', 'LIVESTOCK_FACILITY'))
                                        OR (NOT :checkpoint AND f.is_high_risk))
                                    AND e.entry_result_at >= :from AND e.attempted_at < :at
                                ORDER BY e.entry_result_at DESC, e.entry_id DESC LIMIT 1
                                """,
                        Map.of("vehicle", vehicle, "at", at, "from", at.minusHours(policy.riskHours()),
                                "facility", facility, "checkpoint", isCheckpoint(facilityType)),
                        (rs, i) -> new Risk(rs.getLong(1), rs.getObject(2, OffsetDateTime.class)));
        Long riskId = risk != null && (last == null || !last.completedAt().isAfter(risk.at())) ? risk.id() : null;
        EntryJudgment judgment = EntryJudgment.evaluate(plate, vehicle, at, last, riskId, risk != null);
        Map<String, Object> params = new HashMap<>();
        params.put("vehicle", vehicle);
        params.put("risk", judgment.riskEntryId());
        params.put("plate", plate);
        params.put("judgment", judgment.judgment());
        params.put("reason", judgment.reason());
        params.put("disinfection", judgment.disinfectionId());
        params.put("judgedAt", OffsetDateTime.now(clock));
        params.put("policy", policy.id());
        params.put("command", judgment.gateCommand());
        params.put("reviewStatus", "FULFILLED".equals(judgment.judgment()) ? "NONE" : "PENDING");
        return params;
    }

    private void applyCorrection(Map<String, Object> state, Scope actor, String plate) {
        if (plate.equals(state.get("plate_no"))) {
            return;
        }
        if (!"WAITING".equals(state.get("entry_result"))
                || !("NONE".equals(state.get("review_status")) || "PENDING".equals(state.get("review_status")))) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "진입 결과나 검토 이력이 있는 번호판은 변경할 수 없습니다.");
        }
        OffsetDateTime at = (OffsetDateTime) state.get("attempted_at");
        long id = (Long) state.get("entry_id");
        long facility = (Long) state.get("facility_id");
        String facilityType = facilityType(facility);
        Map<String, Object> params = judgmentParams(facility, facilityType, plate, at, policyAt(at));
        params.put("id", id);
        correctRecognition((Long) state.get("recognition_id"), actor.userId(), plate, OffsetDateTime.now(clock));
        db.update("""
                UPDATE vehicle_entry SET vehicle_id = :vehicle, risk_entry_id = :risk, plate_no = :plate,
                    judgment = :judgment, judgment_reason = :reason, disinfection_id = :disinfection,
                    judged_at = :judgedAt, policy_id = :policy, gate_command = :command, review_status = :reviewStatus
                WHERE entry_id = :id
                """, params);
        if (!params.get("reason").equals(state.get("judgment_reason"))) {
            notifyViolation(id, facility, facilityType, (String) params.get("reason"));
        }
    }

    private void correctRecognition(long id, long actor, String plate, OffsetDateTime at) {
        db.update("""
                UPDATE plate_recognition SET corrected_plate = :plate, corrected_by = :actor, corrected_at = :at
                WHERE recognition_id = :id AND recognized_plate IS DISTINCT FROM :plate
                """, Map.of("id", id, "actor", actor, "plate", plate, "at", at));
        db.update("""
                UPDATE plate_recognition SET corrected_plate = NULL, corrected_by = NULL, corrected_at = NULL
                WHERE recognition_id = :id AND recognized_plate = :plate AND corrected_plate IS NOT NULL
                """, Map.of("id", id, "plate", plate));
    }

    private PlannedRoute plannedRouteAtVisit(long id) {
        PlannedRoute plan = db.optional("""
                SELECT p.route_from, p.route_to FROM vehicle_entry e JOIN driver_travel_plan p USING (vehicle_id)
                WHERE e.entry_id = :id AND p.started_at <= e.attempted_at
                    AND (p.ended_at IS NULL OR p.ended_at > e.attempted_at)
                ORDER BY p.started_at DESC LIMIT 1
                """, Map.of("id", id), (rs, index) -> new PlannedRoute(rs.getString(1), rs.getString(2)));
        return plan == null ? new PlannedRoute(null, null) : plan;
    }

    private record PlannedRoute(String from, String to) {
    }

    private Map<String, Object> visitResponse(long id) {
        Map<String, Object> draft = db.one(VISIT_RESPONSE, Map.of("id", id));
        Object registered = draft.remove("registered");
        Object plate = draft.remove("plateNumber");
        draft.remove("visitId");
        return Map.of("visitId", id, "plateNumber", plate, "registered", registered, "draftCertificate", draft);
    }

    private Map<String, Object> fields(long id, String name, String phone, String species, String from, String to,
            String note, String zone, String region) {
        Map<String, Object> params = new HashMap<>();
        params.put("id", id);
        params.put("name", name);
        params.put("phone", phone);
        params.put("species", species);
        params.put("routeFrom", from);
        params.put("routeTo", to);
        params.put("note", note);
        params.put("zone", zone);
        params.put("region", region);
        return params;
    }

    record Policy(long id, int validityHours, int riskHours, BigDecimal confidence, int duplicateSeconds) {
    }

    private record Risk(long id, OffsetDateTime at) {
    }
}
