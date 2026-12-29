
package com.mobility.mseok.domain.operations.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mobility.mseok.domain.control.dto.NotificationListResponse;
import com.mobility.mseok.domain.control.service.NotificationCreatedEvent;
import com.mobility.mseok.domain.control.support.ControlClock;
import com.mobility.mseok.domain.control.support.NotificationAudience;
import com.mobility.mseok.domain.operations.dto.OperationRequests.EntryDecision;
import com.mobility.mseok.domain.operations.dto.OperationRequests.GateResult;
import com.mobility.mseok.domain.operations.dto.OperationRequests.PlateCorrection;
import com.mobility.mseok.domain.operations.dto.OperationRequests.PlateEvent;
import com.mobility.mseok.domain.operations.dto.OperationRequests.VisitCreate;
import com.mobility.mseok.domain.operations.repository.OperationRepository;
import com.mobility.mseok.domain.operations.service.EntryJudgment.Disinfection;
import com.mobility.mseok.domain.operations.service.PlateEventStream.PlateEventStored;
import com.mobility.mseok.domain.vehicle.PlateNumberNormalizer;
import com.mobility.mseok.domain.vehicle.service.DriverTravelPlanService;
import com.mobility.mseok.global.exception.BusinessException;
import com.mobility.mseok.global.exception.ErrorCode;
import com.mobility.mseok.global.security.FacilityAccess.Scope;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class VisitCommandService {

    private static final String EVENT_RESPONSE = """
            SELECT r.recognition_id AS "eventId", e.entry_id AS "entryId", e.judgment,
                e.judgment_reason AS "judgmentReason",
                CASE WHEN e.entry_id IS NULL THEN 'HOLD' ELSE e.gate_command END AS "gateCommand",
                coalesce(original.corrected_plate, e.plate_no, r.recognized_plate) AS "plateNumber",
                r.recognized_plate AS "recognizedPlate", original.corrected_plate AS "correctedPlate",
                r.detection_confidence AS "detectionConfidence", r.ocr_confidence AS "ocrConfidence",
                e.vehicle_id IS NOT NULL AS registered,
            """ + RecognitionQueryService.CANDIDATE_REGISTRATION_COLUMN + """
                e.manual_decision AS "manualDecision",
                e.entry_result AS "entryResult", e.violation_type AS "violationType"
            FROM plate_recognition r
            JOIN plate_recognition original ON original.recognition_id = coalesce(r.duplicate_of_id, r.recognition_id)
            LEFT JOIN vehicle_entry e ON e.recognition_id = coalesce(r.duplicate_of_id, r.recognition_id)
            WHERE r.recognition_id = :id
            """;

    private final OperationRepository db;
    private final Clock clock;
    private final ApplicationEventPublisher eventPublisher;
    private final DriverTravelPlanService travelPlans;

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
        if ("SUCCESS".equals(result)
                && (plate == null || event.detectionConfidence() == null || event.ocrConfidence() == null)) {
            throw new BusinessException(ErrorCode.INVALID_INPUT, "인식 성공 이벤트에는 번호판과 탐지·OCR 신뢰도가 필요합니다.");
        }
        OffsetDateTime at = event.detectedAt();
        if (at.isAfter(OffsetDateTime.now(clock))) {
            throw new BusinessException(ErrorCode.INVALID_INPUT, "미래의 인식 시각을 등록할 수 없습니다.");
        }
        Policy policy = policyAt(at);
        if ("SUCCESS".equals(result)
                && (event.detectionConfidence().compareTo(policy.minDetectionConfidence()) < 0
                        || event.ocrConfidence().compareTo(policy.minOcrConfidence()) < 0)) {
            result = "LOW_CONFIDENCE";
        }
        // 거점소독시설은 유효한 인식 번호로 등록 여부를 판단하고, 미등록 차량만 관리자가 출입을 판정한다.
        // 축산관계시설·검문소의 진입 판단과 인식 신뢰도 기록에는 기존 기준을 적용한다.
        boolean hub = "DISINFECTION_HUB".equals(facilityType(event.facilityId()));
        boolean eligible = "SUCCESS".equals(result) || ("LOW_CONFIDENCE".equals(result) && plate != null && hub);
        String eligiblePlate = eligible ? plate : null;
        Long duplicate = duplicate(event.facilityId(), eligiblePlate, at, policy.duplicateSeconds());
        long recognitionId = insertRecognition(event.facilityId(), event.cameraCode(), at, plate,
                event.detectionConfidence(), event.ocrConfidence(), result, event.imagePath(), event.eventKey(),
                duplicate);
        // 거점에서 번호를 읽지 못한 인식은 관리자가 번호판을 입력할 때 방문으로 연결한다.
        if (duplicate == null && (!hub || eligible)) {
            insertEntry(recognitionId, event.facilityId(), eligiblePlate, at, policy);
        }
        eventPublisher.publishEvent(new PlateEventStored(event.facilityId(), recognitionId, at, result,
                plate != null, event.eventKey().startsWith("ultrasonic-")));
        return db.one(EVENT_RESPONSE, Map.of("id", recognitionId));
    }

    @Transactional
    public Map<String, Object> recordGate(long eventId, GateResult result) {
        Map<String, Object> entry = db.one("""
                SELECT e.*, r.recognized_at AS event_recognized_at
                FROM vehicle_entry e JOIN plate_recognition r
                    ON e.recognition_id = coalesce(r.duplicate_of_id, r.recognition_id)
                WHERE r.recognition_id = :event FOR UPDATE OF e
                """, Map.of("event", eventId));
        long id = (Long) entry.get("entry_id");
        String actual = result.entryResult().name();
        String expectedCommand = (String) entry.get("gate_command");
        OffsetDateTime occurredAt = result.occurredAt().truncatedTo(ChronoUnit.MICROS);
        if (occurredAt.isAfter(OffsetDateTime.now(clock))) {
            throw new BusinessException(ErrorCode.INVALID_INPUT, "미래의 출입 결과를 등록할 수 없습니다.");
        }
        OffsetDateTime previous = (OffsetDateTime) entry.get("entry_result_at");
        if (previous == null && occurredAt.isBefore((OffsetDateTime) entry.get("attempted_at"))
                && occurredAt.isBefore((OffsetDateTime) entry.get("event_recognized_at"))) {
            throw new BusinessException(ErrorCode.INVALID_INPUT, "출입 결과 시각이 방문 시각보다 앞설 수 없습니다.");
        }
        if (previous != null && (!previous.isEqual(occurredAt) || !actual.equals(entry.get("entry_result")))) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "이 출입 건에는 이미 결과가 기록되었습니다.");
        }
        if (previous == null) {
            // 장비 결과를 먼저 저장하면 시설 관리자가 진입을 승인하거나 거절할 수 없게 된다.
            if (isLivestock(facilityType((Long) entry.get("facility_id")))) {
                throw new BusinessException(ErrorCode.STATE_CONFLICT,
                        "축산관계시설의 출입 결과는 시설 관리자의 승인 또는 거절로만 기록합니다.");
            }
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
        Map<String, Object> response = db.one("""
                SELECT entry_id AS "entryId", entry_result AS "entryResult", violation_type AS "violationType",
                    violation_detected_at AS "violationDetectedAt" FROM vehicle_entry WHERE entry_id = :id
                """, Map.of("id", id));
        response.put("eventId", eventId);
        response.put("mismatchDetected", mismatch);
        return response;
    }

    @Transactional
    public Map<String, Object> create(Scope actor, VisitCreate request) {
        Long scopedFacility = actor.restrict(request.facilityId());
        String plate = PlateNumberNormalizer.normalizeAndValidate(request.plateNumber());
        long entry;
        if (request.recognitionId() == null) {
            if (scopedFacility == null) {
                throw new BusinessException(ErrorCode.INVALID_INPUT, "시설을 선택해 주세요.");
            }
            requireActiveHub(scopedFacility);
            db.lockFacility(scopedFacility);
            OffsetDateTime now = OffsetDateTime.now(clock);
            long recognition = insertRecognition(scopedFacility, null, now, null, null, null, "FAIL", null, null, null);
            correctRecognition(recognition, actor.userId(), plate, now);
            entry = insertEntry(recognition, scopedFacility, plate, now, policyAt(now));
        } else {
            Map<String, Object> scopeParams = new HashMap<>();
            scopeParams.put("id", request.recognitionId());
            scopeParams.put("facility", scopedFacility);
            Map<String, Object> lookup = db.one("""
                    SELECT coalesce(r.duplicate_of_id, r.recognition_id) AS original_id, r.facility_id
                    FROM plate_recognition r
                    WHERE r.recognition_id = :id AND r.facility_id = coalesce(:facility, r.facility_id)
                    """, scopeParams);
            long facility = (Long) lookup.get("facility_id");
            long originalId = (Long) lookup.get("original_id");
            db.lockFacility(facility);
            Map<String, Object> recognition = db.one("""
                    SELECT recognition_id, recognized_at FROM plate_recognition
                    WHERE recognition_id = :id AND facility_id = :facility
                    FOR UPDATE
                    """, Map.of("id", originalId, "facility", facility));
            Long existing = db.optional("SELECT entry_id FROM vehicle_entry WHERE recognition_id = :id",
                    Map.of("id", originalId), (rs, index) -> rs.getLong(1));
            if (existing == null) {
                OffsetDateTime attempt = (OffsetDateTime) recognition.get("recognized_at");
                correctRecognition(originalId, actor.userId(), plate, OffsetDateTime.now(clock));
                entry = insertEntry(originalId, facility, plate, attempt, policyAt(attempt));
            } else {
                Map<String, Object> state = lockVisit(actor, existing);
                ensureNotDisinfected(existing);
                applyCorrection(state, actor, plate);
                entry = existing;
            }
        }
        return visitResponse(entry);
    }

    @Transactional
    public Map<String, Object> correctPlate(Scope actor, long id, PlateCorrection request) {
        String plate = PlateNumberNormalizer.normalizeAndValidate(request.plateNumber());
        Map<String, Object> state = lockVisitWithFacility(actor, id);
        ensureNotDisinfected(id);
        applyCorrection(state, actor, plate);
        return visitResponse(id);
    }

    @Transactional
    public Map<String, Object> decideEntry(Scope actor, long id, EntryDecision request) {
        Map<String, Object> entry = lockVisit(actor, id);
        long facility = (Long) entry.get("facility_id");
        if (!"DISINFECTION_HUB".equals(facilityType(facility)) || entry.get("vehicle_id") != null
                || entry.get("plate_no") == null) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "거점소독시설의 미등록 차량만 수동 판정할 수 있습니다.");
        }
        String decision = request.decision().name();
        // 출입 사유만으로 판정할 수 있고 기존 클라이언트가 보내는 방문 목적도 저장한다.
        String purpose = request.visitPurpose() == null || request.visitPurpose().isBlank()
                ? null
                : request.visitPurpose().trim();
        String reason = request.reason().trim();
        if (entry.get("manual_decision") != null) {
            if (!decision.equals(entry.get("manual_decision")) || !Objects.equals(purpose, entry.get("visit_purpose"))
                    || !reason.equals(entry.get("manual_decision_reason"))) {
                throw new BusinessException(ErrorCode.STATE_CONFLICT, "이미 수동 출입 판정이 기록되었습니다.");
            }
        } else {
            if (!"WAITING".equals(entry.get("entry_result"))) {
                throw new BusinessException(ErrorCode.STATE_CONFLICT, "출입 결과가 확정된 방문은 판정할 수 없습니다.");
            }
            Map<String, Object> params = new HashMap<>(Map.of("decision", decision, "reason", reason,
                    "actor", actor.userId(), "at", OffsetDateTime.now(clock),
                    "command", "APPROVED".equals(decision) ? "OPEN" : "HOLD", "id", id));
            params.put("purpose", purpose);
            db.update("""
                    UPDATE vehicle_entry SET manual_decision = :decision, visit_purpose = :purpose,
                        manual_decision_reason = :reason, manual_decided_by = :actor, manual_decided_at = :at,
                        gate_command = :command WHERE entry_id = :id
                    """, params);
        }
        return db.one(
                """
                        SELECT entry_id AS "entryId", manual_decision AS "manualDecision",
                            visit_purpose AS "visitPurpose", manual_decision_reason AS reason,
                            manual_decided_by AS "decidedBy", manual_decided_at AS "decidedAt",
                            gate_command AS "gateCommand", entry_result AS "entryResult"
                        FROM vehicle_entry WHERE entry_id = :id
                        """,
                Map.of("id", id));
    }

    public Map<String, Object> lockVisitWithFacility(Scope actor, long id) {
        Map<String, Object> scopeParams = new HashMap<>();
        scopeParams.put("id", id);
        scopeParams.put("facility", actor.facilityId());
        long facility = (Long) db.one("""
                SELECT facility_id FROM vehicle_entry WHERE entry_id = :id
                    AND facility_id = coalesce(:facility, facility_id)
                """, scopeParams).get("facility_id");
        db.lockFacility(facility);
        return lockVisit(actor, id);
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
                SELECT policy_id, disinfect_valid_hours, redisinfect_window_hours,
                    min_detection_confidence, min_ocr_confidence, duplicate_window_sec
                FROM judgment_policy WHERE effective_from <= :at AND coalesce(effective_to, 'infinity') > :at
                ORDER BY effective_from DESC, policy_id DESC LIMIT 1
                """, Map.of("at", at), (rs, i) -> new Policy(rs.getLong(1), rs.getInt(2), rs.getInt(3),
                rs.getBigDecimal(4), rs.getBigDecimal(5), rs.getInt(6)));
        if (policy == null) {
            throw new BusinessException(ErrorCode.POLICY_UNAVAILABLE);
        }
        return policy;
    }

    private long insertRecognition(long facility, String camera, OffsetDateTime at, String plate,
            BigDecimal detectionConfidence, BigDecimal ocrConfidence, String result, String image, String key,
            Long duplicate) {
        Map<String, Object> params = new HashMap<>();
        params.put("facility", facility);
        params.put("camera", camera);
        params.put("at", at);
        params.put("plate", plate);
        params.put("detectionConfidence", detectionConfidence);
        params.put("ocrConfidence", ocrConfidence);
        params.put("result", result);
        params.put("image", image);
        params.put("key", key);
        params.put("duplicate", duplicate);
        return (Long) db.one("""
                INSERT INTO plate_recognition (facility_id, camera_code, recognized_at, recognized_plate,
                    detection_confidence, ocr_confidence, result, image_path, event_key, duplicate_of_id)
                VALUES (:facility, :camera, :at, :plate, :detectionConfidence, :ocrConfidence,
                    :result, :image, :key, :duplicate)
                RETURNING recognition_id
                """, params).get("recognition_id");
    }

    private Long duplicate(long facility, String plate, OffsetDateTime at, int seconds) {
        if (plate == null || seconds == 0) {
            return null;
        }
        return db.optional("""
                SELECT r.recognition_id FROM plate_recognition r JOIN vehicle_entry e USING (recognition_id)
                WHERE r.facility_id = :facility AND (r.recognized_plate = :plate OR e.plate_no = :plate)
                    AND e.plate_no IS NOT NULL AND r.duplicate_of_id IS NULL
                    AND r.recognized_at BETWEEN :from AND :to
                ORDER BY abs(extract(epoch FROM (r.recognized_at - CAST(:at AS timestamptz)))), r.recognition_id
                LIMIT 1
                """, Map.of("facility", facility, "plate", plate, "from", at.minusSeconds(seconds), "at", at,
                "to", at.plusSeconds(seconds)),
                (rs, i) -> rs.getLong(1));
    }

    private long insertEntry(long recognition, long facility, String plate, OffsetDateTime at, Policy policy) {
        String facilityType = facilityType(facility);
        Map<String, Object> params = judgmentParams(facility, facilityType, plate, at, policy);
        // 출입 기록의 차량 FK를 저장하기 전에 운행·GPS와 동일한 차량 잠금 순서를 적용한다.
        travelPlans.lockVehicles((Long) params.get("vehicle"), null);
        params.put("recognition", recognition);
        params.put("facility", facility);
        params.put("at", at);
        long id = (Long) db.one("""
                INSERT INTO vehicle_entry (recognition_id, facility_id, vehicle_id, risk_entry_id, plate_no,
                    attempted_at, judgment, judgment_reason, disinfection_id, judged_at, policy_id,
                    gate_command, review_status, violation_type, violation_detected_at)
                VALUES (:recognition, :facility, :vehicle, :risk, :plate, :at, :judgment, :reason,
                    :disinfection, :judgedAt, :policy, :command, :reviewStatus, :violationType,
                    :violationDetectedAt)
                RETURNING entry_id
                """, params).get("entry_id");
        linkTravelEntry(id, facilityType, (Long) params.get("vehicle"), at);
        if (isLivestock(facilityType)) {
            notifyArrival(id, facility, LivestockArrival.of((String) params.get("reason")));
        }
        if ("DISINFECTION_HUB".equals(facilityType) && "UNREGISTERED".equals(params.get("reason"))) {
            notifyUnregistered(id, facility);
        }
        return id;
    }

    private String facilityType(long facility) {
        return (String) db.one("SELECT facility_type FROM facility WHERE facility_id = :id",
                Map.of("id", facility)).get("facility_type");
    }

    private boolean isLivestock(String facilityType) {
        return "LIVESTOCK_FACILITY".equals(facilityType);
    }

    private void linkTravelEntry(long id, String facilityType, Long vehicle, OffsetDateTime at) {
        if (vehicle == null) {
            return;
        }
        boolean departure = "DISINFECTION_HUB".equals(facilityType);
        if (departure || isLivestock(facilityType)) {
            travelPlans.linkEntry(id, vehicle, at, departure);
        }
    }

    private void notifyArrival(long id, long facility, LivestockArrival arrival) {
        notifyEntry(id, facility, "FACILITY", "VISIT", arrival.severity(), arrival.title(), arrival.message(),
                NotificationAudience.FACILITY);
        if (arrival.violationType() != null) {
            notifyViolation(id, facility, arrival.title(), arrival.message());
        }
    }

    // 도착 판정과 수동 거절 모두 같은 탐지 상세로 이동하도록 통합관리자에게 전송한다.
    void notifyViolation(long id, long facility, String title, String message) {
        notifyEntry(id, facility, "VIOLATION", "VIOLATION", "WARNING", title, message, NotificationAudience.CONTROL);
    }

    void notifyCertificateUsed(long visitId, long facilityId, long certificateId) {
        // 사용한 필증에 붙은 승인 대기 알림은 숨기고 현재 처리 결과를 전송한다.
        db.update("""
                UPDATE notification n SET audience = 'HIDDEN'
                FROM vehicle_entry e
                WHERE n.target_id = e.entry_id AND e.disinfection_id = :certificate
                    AND n.target_type = 'VISIT' AND n.audience = 'FACILITY'
                    AND n.title = '차량 도착 · 소독필증 유효'
                """, Map.of("certificate", certificateId));
        notifyEntry(visitId, facilityId, "FACILITY", "VISIT", "INFO", "진입 승인 · 소독필증 사용 완료",
                "차량 진입이 승인되어 소독필증 사용이 완료되었습니다.", NotificationAudience.FACILITY);
    }

    private void notifyUnregistered(long id, long facility) {
        notifyEntry(id, facility, "FACILITY", "VISIT", "WARNING", "미등록 차량 감지",
                "방문 목적과 진입 여부를 확인해 주세요.", NotificationAudience.FACILITY);
    }

    private void notifyEntry(long id, long facility, String category, String target, String severity, String title,
            String message, NotificationAudience audience) {
        OffsetDateTime now = OffsetDateTime.now(clock).withOffsetSameInstant(ControlClock.KST_OFFSET);
        long notificationId = ((Number) db.one(
                """
                        INSERT INTO notification (facility_id, category, severity, title, message,
                            target_type, target_id, created_at, audience)
                        VALUES (:facility, :category, :severity, :title, :message,
                            :target, :id, :now, :audience)
                        RETURNING notification_id
                        """,
                Map.of("facility", facility, "category", category, "severity", severity, "target", target,
                        "title", title, "message", message, "id", id, "now", now, "audience", audience.name()))
                .get("notification_id")).longValue();
        eventPublisher.publishEvent(new NotificationCreatedEvent(
                facility,
                new NotificationListResponse.Item(
                        notificationId, category, severity, title, message, target, id, false, now),
                audience));
    }

    private boolean isCheckpoint(String facilityType) {
        return "CHECKPOINT".equals(facilityType);
    }

    private Map<String, Object> judgmentParams(long facility, String facilityType, String plate, OffsetDateTime at,
            Policy policy) {
        Long vehicle = plate == null ? null : registeredVehicle(plate, at);
        boolean livestock = isLivestock(facilityType);
        boolean hub = "DISINFECTION_HUB".equals(facilityType);
        Disinfection last = vehicle == null ? null : lastDisinfection(plate, at, livestock);
        Risk risk = vehicle != null && isCheckpoint(facilityType)
                ? checkpointRisk(vehicle, facility, at, policy.riskHours())
                : null;
        Long riskId = risk != null && (last == null || !last.completedAt().isAfter(risk.at())) ? risk.id() : null;
        // 거점은 이전 필증을 미리보기용으로만 연결한다. 이번 방문의 이행 여부는 소독 완료 시 결정된다.
        EntryJudgment judgment = EntryJudgment.evaluate(plate, vehicle, at, hub ? null : last, riskId, risk != null);
        Map<String, Object> params = new HashMap<>();
        params.put("vehicle", vehicle);
        params.put("risk", judgment.riskEntryId());
        params.put("plate", plate);
        params.put("judgment", judgment.judgment());
        params.put("reason", judgment.reason());
        Long disinfection = judgment.disinfectionId();
        if (hub && last != null && last.validUntil().isAfter(at)) {
            disinfection = last.id();
        }
        params.put("disinfection", disinfection);
        params.put("judgedAt", OffsetDateTime.now(clock));
        params.put("policy", policy.id());
        // 축산관계시설은 필증이 유효해도 시설 관리자가 승인하기 전에는 차단기를 열지 않는다.
        params.put("command", livestock ? "HOLD" : hub && vehicle != null ? "OPEN" : judgment.gateCommand());
        String violationType = livestock ? LivestockArrival.of(judgment.reason()).violationType() : null;
        params.put("violationType", violationType);
        params.put("violationDetectedAt", violationType == null ? null : at);
        params.put("reviewStatus", violationType == null ? "NONE" : "PENDING");
        return params;
    }

    // 통제초소만 다른 초소와 축산관계시설의 최근 진입 이후에 재소독했는지 확인한다.
    private Risk checkpointRisk(long vehicle, long facility, OffsetDateTime at, int hours) {
        return db.optional("""
                SELECT entry_id, entry_result_at
                FROM vehicle_entry e JOIN facility f USING (facility_id)
                WHERE e.vehicle_id = :vehicle AND e.entry_result = 'ENTERED'
                    AND e.facility_id <> :facility AND f.facility_type IN ('CHECKPOINT', 'LIVESTOCK_FACILITY')
                    AND e.entry_result_at BETWEEN :from AND :at AND e.attempted_at < :at
                ORDER BY e.entry_result_at DESC, e.entry_id DESC LIMIT 1
                """,
                Map.of("vehicle", vehicle, "at", at, "from", at.minusHours(hours), "facility", facility),
                (rs, i) -> new Risk(rs.getLong(1), rs.getObject(2, OffsetDateTime.class)));
    }

    private Long registeredVehicle(String plate, OffsetDateTime at) {
        return db.optional("""
                SELECT vehicle_id FROM vehicle WHERE plate_no = :plate AND status = 'ACTIVE' AND registered_at <= :at
                """, Map.of("plate", plate, "at", at), (rs, i) -> rs.getLong(1));
    }

    private Disinfection lastDisinfection(String plate, OffsetDateTime at, boolean requireCertificate) {
        return db.optional("""
                SELECT disinfection_id, completed_at, valid_until, (:requireCertificate AND used_at IS NOT NULL) AS used
                FROM disinfection
                WHERE plate_no = :plate AND completed_at <= :at
                    AND (NOT :requireCertificate OR (certificate_no IS NOT NULL AND certificate_at <= :at))
                ORDER BY completed_at DESC, disinfection_id DESC LIMIT 1
                """ + (requireCertificate ? " FOR SHARE" : ""),
                Map.of("plate", plate, "at", at, "requireCertificate", requireCertificate),
                (rs, i) -> new Disinfection(rs.getLong(1), rs.getObject(2, OffsetDateTime.class),
                        rs.getObject(3, OffsetDateTime.class), rs.getBoolean("used")));
    }

    void applyCorrection(Map<String, Object> state, Scope actor, String plate) {
        if (plate.equals(state.get("plate_no"))) {
            return;
        }
        if (state.get("manual_decision") != null || !"WAITING".equals(state.get("entry_result"))
                || !("NONE".equals(state.get("review_status")) || "PENDING".equals(state.get("review_status")))) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "진입 결과나 검토 이력이 있는 번호판은 변경할 수 없습니다.");
        }
        OffsetDateTime at = (OffsetDateTime) state.get("attempted_at");
        long id = (Long) state.get("entry_id");
        long facility = (Long) state.get("facility_id");
        String facilityType = facilityType(facility);
        Map<String, Object> params = judgmentParams(facility, facilityType, plate, at, policyAt(at));
        params.put("id", id);
        Long previousVehicle = (Long) state.get("vehicle_id");
        Long vehicle = (Long) params.get("vehicle");
        travelPlans.lockVehicles(previousVehicle, vehicle);
        if (previousVehicle != null && !Objects.equals(previousVehicle, vehicle)) {
            travelPlans.unlinkEntry(id, previousVehicle);
        }
        correctRecognition((Long) state.get("recognition_id"), actor.userId(), plate, OffsetDateTime.now(clock));
        db.update("""
                UPDATE vehicle_entry SET vehicle_id = :vehicle, risk_entry_id = :risk, plate_no = :plate,
                    judgment = :judgment, judgment_reason = :reason, disinfection_id = :disinfection,
                    judged_at = :judgedAt, policy_id = :policy, gate_command = :command, review_status = :reviewStatus,
                    violation_type = :violationType, violation_detected_at = :violationDetectedAt
                WHERE entry_id = :id
                """, params);
        if (!Objects.equals(previousVehicle, vehicle)) {
            linkTravelEntry(id, facilityType, vehicle, at);
        }
        if (isLivestock(facilityType)) {
            LivestockArrival arrival = LivestockArrival.of((String) params.get("reason"));
            if (!arrival.equals(LivestockArrival.of((String) state.get("judgment_reason")))) {
                // 정정 전 판정의 알림은 기록만 남기고, 두 관리자에게 현재 판정의 알림만 보여 준다.
                db.update("""
                        UPDATE notification SET audience = 'HIDDEN'
                        WHERE target_id = :id AND (category = 'VIOLATION' AND target_type = 'VIOLATION'
                            OR category = 'FACILITY' AND target_type = 'VISIT')
                        """, Map.of("id", id));
                notifyArrival(id, facility, arrival);
            }
        }
        if ("DISINFECTION_HUB".equals(facilityType) && !params.get("reason").equals(state.get("judgment_reason"))) {
            if ("UNREGISTERED".equals(state.get("judgment_reason"))) {
                db.update(
                        """
                                UPDATE notification SET audience = 'HIDDEN'
                                WHERE category = 'FACILITY' AND target_type = 'VISIT' AND target_id = :id
                                """,
                        Map.of("id", id));
            }
            if ("UNREGISTERED".equals(params.get("reason"))) {
                notifyUnregistered(id, facility);
            }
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

    private void requireActiveHub(long facility) {
        db.one("""
                SELECT facility_id FROM facility WHERE facility_id = :id AND is_active AND facility_type =
                    'DISINFECTION_HUB'
                """, Map.of("id", facility));
    }

    private void ensureNotDisinfected(long entryId) {
        if (db.count("SELECT count(*) FROM disinfection WHERE entry_id = :id", Map.of("id", entryId)) > 0) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "이미 소독필증이 발급된 방문의 번호판은 변경할 수 없습니다.");
        }
    }

    private Map<String, Object> visitResponse(long id) {
        return db.one("""
                SELECT e.entry_id AS "visitId", e.recognition_id AS "recognitionId",
                    coalesce(r.corrected_plate, e.plate_no, r.recognized_plate) AS "plateNumber",
                    r.recognized_plate AS "recognizedPlate", r.corrected_plate AS "correctedPlate",
                    e.vehicle_id IS NOT NULL AS registered, e.judgment, e.judgment_reason AS "judgmentReason",
                    e.gate_command AS "gateCommand", e.entry_result AS "entryResult",
                    e.manual_decision AS "manualDecision"
                FROM vehicle_entry e JOIN plate_recognition r USING (recognition_id)
                WHERE e.entry_id = :id
                """, Map.of("id", id));
    }

    void confirmTravelArrival(long entryId) {
        travelPlans.confirmArrival(entryId);
    }

    PlannedRoute plannedRouteAtVisit(long id) {
        PlannedRoute plan = db.optional("""
                SELECT p.plan_id, p.route_from, p.destination_facility_id, p.started_without_route
                FROM vehicle_entry e JOIN driver_travel_plan p USING (vehicle_id)
                WHERE e.entry_id = :id
                    AND (p.departure_entry_id = e.entry_id OR (p.started_at <= e.attempted_at
                        AND (p.ended_at IS NULL OR p.ended_at > e.attempted_at)))
                ORDER BY (p.departure_entry_id = e.entry_id) DESC NULLS LAST,
                    p.started_at DESC, p.plan_id DESC LIMIT 1
                """, Map.of("id", id), (rs, index) -> new PlannedRoute(rs.getLong(1), rs.getString(2),
                        rs.getObject(3, Long.class), rs.getBoolean(4)));
        return plan == null ? new PlannedRoute(null, null, null, false) : plan;
    }

    record PlannedRoute(Long id, String from, Long destinationFacilityId, boolean startedWithoutRoute) {
    }

    record Policy(long id, int validityHours, int riskHours,
            BigDecimal minDetectionConfidence, BigDecimal minOcrConfidence, int duplicateSeconds) {
    }

    private record Risk(long id, OffsetDateTime at) {
    }
}
