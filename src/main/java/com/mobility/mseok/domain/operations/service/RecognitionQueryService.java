
package com.mobility.mseok.domain.operations.service;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mobility.mseok.domain.operations.repository.OperationRepository;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class RecognitionQueryService {

    // 확정되지 않은 인식 번호는 등록 여부만 조회하고 출입 기록의 차량 연결은 정정 단계에서 확정한다.
    static final String CANDIDATE_REGISTRATION_COLUMN = """
            CASE WHEN e.plate_no IS NULL AND r.result <> 'SUCCESS' AND r.recognized_plate IS NOT NULL THEN
                EXISTS (SELECT 1 FROM vehicle candidate WHERE candidate.plate_no = r.recognized_plate
                    AND candidate.status = 'ACTIVE' AND candidate.registered_at <= r.recognized_at)
            END AS "candidateRegistered",
            """;

    private static final String EVENT_COLUMNS = """
            SELECT r.recognition_id AS "eventId", r.recognition_id AS "recognitionId",
                r.recognized_at AS "recognizedAt",
                coalesce(original.corrected_plate, e.plate_no, r.recognized_plate) AS "plateNumber",
                r.result AS "recognitionStatus",
                r.detection_confidence AS "detectionConfidence", r.ocr_confidence AS "ocrConfidence",
                coalesce(v.vehicle_type, d.vehicle_type) AS "vehicleCategory",
                coalesce(d.driver_name, u.user_name) AS driver_name,
                coalesce(d.driver_phone, u.phone) AS driver_phone,
                e.vehicle_id IS NOT NULL AS registered,
            """ + CANDIDATE_REGISTRATION_COLUMN + """
                e.entry_id AS "visitId", e.judgment, e.judgment_reason AS "judgmentReason",
                e.gate_command AS "gateCommand", e.entry_result AS "entryResult",
                e.manual_decision AS "manualDecision", e.visit_purpose AS "visitPurpose",
                e.manual_decision_reason AS "manualDecisionReason", e.violation_type AS "violationType",
                CASE WHEN r.image_path LIKE 'https://%' THEN r.image_path END AS "snapshotUrl"
            """;

    // 중복 인식 건도 같은 방문에 속하므로 최초 인식 건에 저장된 정정값을 읽는다.
    private static final String JOINS = """
            FROM plate_recognition r
            JOIN plate_recognition original ON original.recognition_id = coalesce(r.duplicate_of_id, r.recognition_id)
                AND original.facility_id = r.facility_id
            LEFT JOIN vehicle_entry e ON e.recognition_id = original.recognition_id
            LEFT JOIN vehicle v ON v.vehicle_id = e.vehicle_id
            LEFT JOIN user_account u ON u.user_id = v.owner_user_id
            LEFT JOIN disinfection d ON d.entry_id = e.entry_id
            """;

    private final OperationRepository db;
    private final Clock clock;

    public Map<String, Object> events(Long facility, String camera, OffsetDateTime since, Long afterEventId) {
        Map<String, Object> params = new HashMap<>();
        params.put("camera", camera);
        params.put("facility", facility);
        params.put("since", since == null ? OffsetDateTime.now(clock).minusMinutes(5) : since);
        params.put("afterEvent", afterEventId == null ? Long.MAX_VALUE : afterEventId);
        // 시연용 운행 이력에는 당일 미래 기록도 있어 실시간 카메라의 조회 커서를 앞당길 수 있다.
        var events = db.list(EVENT_COLUMNS + JOINS + """
                WHERE r.facility_id = coalesce(:facility, r.facility_id)
                    AND (r.camera_code IS NULL OR r.camera_code NOT LIKE 'DEMO-CAM-%')
                    AND (CAST(:camera AS text) IS NULL OR r.camera_code = :camera)
                    AND (r.recognized_at > :since
                        OR (r.recognized_at = :since AND r.recognition_id > :afterEvent))
                ORDER BY r.recognized_at ASC, r.recognition_id ASC LIMIT 100
                """, params);
        events.forEach(CertificateService::maskDriver);
        Map<String, Object> result = new HashMap<>();
        result.put("events", events);
        if (!events.isEmpty()) {
            Map<String, Object> last = events.getLast();
            result.put("nextCursor", Map.of("since", last.get("recognizedAt"), "afterEventId", last.get("eventId")));
        }
        return result;
    }

    public Map<String, Object> event(long facility, long recognitionId) {
        Map<String, Object> result = db.one(EVENT_COLUMNS + JOINS + """
                WHERE r.recognition_id = :id AND r.facility_id = :facility
                """, Map.of("id", recognitionId, "facility", facility));
        CertificateService.maskDriver(result);
        return result;
    }

    public Map<String, Object> detail(Long facility, long id) {
        Map<String, Object> params = new HashMap<>();
        params.put("id", id);
        params.put("facility", facility);
        Map<String, Object> result = db.one("""
                SELECT r.recognition_id AS "recognitionId", r.recognized_at AS "recognizedAt",
                    r.recognized_plate AS "recognizedPlate", original.corrected_plate AS "correctedPlate",
                    coalesce(original.corrected_plate, e.plate_no, r.recognized_plate) AS "plateNumber",
                    e.vehicle_id IS NOT NULL AS registered,
                """ + CANDIDATE_REGISTRATION_COLUMN + """
                    e.judgment, e.judgment_reason AS "judgmentReason", e.gate_command AS "gateCommand",
                    e.entry_result AS "entryResult", e.manual_decision AS "manualDecision",
                    e.visit_purpose AS "visitPurpose", e.manual_decision_reason AS "manualDecisionReason",
                    e.violation_type AS "violationType",
                    r.detection_confidence AS "detectionConfidence", r.ocr_confidence AS "ocrConfidence",
                    r.result, CASE WHEN r.image_path LIKE 'https://%' THEN r.image_path END AS "imageUrl",
                    coalesce(v.vehicle_type, d.vehicle_type) AS "vehicleCategory",
                    coalesce(d.driver_name, u.user_name) AS driver_name,
                    coalesce(d.driver_phone, u.phone) AS driver_phone,
                    coalesce(d.route_from, plan.route_from) AS "routeFrom",
                    dest.facility_name AS "routeTo", dest.facility_id AS "destinationFacilityId",
                    coalesce(plan.started_without_route, false) AS "startedWithoutRoute",
                    e.entry_id AS "visitId", d.disinfection_id AS "certificateId"
                """ + JOINS + """
                LEFT JOIN LATERAL (
                    SELECT route_from, destination_facility_id, started_without_route FROM driver_travel_plan tp
                    WHERE tp.vehicle_id = e.vehicle_id
                        AND (tp.departure_entry_id = e.entry_id OR (tp.started_at <= e.attempted_at
                            AND (tp.ended_at IS NULL OR tp.ended_at > e.attempted_at)))
                    ORDER BY (tp.departure_entry_id IS NOT DISTINCT FROM e.entry_id) DESC,
                        tp.started_at DESC, tp.plan_id DESC LIMIT 1
                ) plan ON TRUE
                LEFT JOIN facility dest ON dest.facility_id = CASE WHEN d.disinfection_id IS NOT NULL
                    THEN d.destination_facility_id ELSE plan.destination_facility_id END
                WHERE r.recognition_id = :id AND r.facility_id = coalesce(:facility, r.facility_id)
                """, params);
        CertificateService.maskDriver(result);
        return result;
    }
}
