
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

    private static final String EVENT_COLUMNS = """
            SELECT r.recognition_id AS "eventId", r.recognition_id AS "recognitionId",
                r.recognized_at AS "recognizedAt",
                coalesce(original.corrected_plate, e.plate_no, r.recognized_plate) AS "plateNumber",
                r.result AS "recognitionStatus",
                r.confidence, coalesce(v.vehicle_type, p.vehicle_type) AS "vehicleCategory",
                coalesce(p.driver_name, u.user_name) AS driver_name,
                coalesce(p.driver_phone, u.phone) AS driver_phone,
                e.vehicle_id IS NOT NULL AS registered,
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
            LEFT JOIN visit_disinfection_draft p ON p.entry_id = e.entry_id
            """;

    private final OperationRepository db;
    private final Clock clock;

    public Map<String, Object> events(Long facility, String camera, OffsetDateTime since, Long afterEventId) {
        Map<String, Object> params = new HashMap<>();
        params.put("camera", camera);
        params.put("facility", facility);
        params.put("since", since == null ? OffsetDateTime.now(clock).minusMinutes(5) : since);
        params.put("afterEvent", afterEventId == null ? Long.MAX_VALUE : afterEventId);
        var events = db.list(EVENT_COLUMNS + JOINS + """
                WHERE r.facility_id = coalesce(:facility, r.facility_id)
                    AND coalesce(original.corrected_plate, e.plate_no, r.recognized_plate) IS NOT NULL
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
                    r.confidence, r.result, CASE WHEN r.image_path LIKE 'https://%' THEN r.image_path END AS "imageUrl",
                    coalesce(v.vehicle_type, p.vehicle_type) AS "vehicleCategory",
                    coalesce(p.driver_name, u.user_name) AS driver_name,
                    coalesce(p.driver_phone, u.phone) AS driver_phone,
                    coalesce(p.route_from, plan.route_from) AS "routeFrom",
                    coalesce(p.route_to, plan.route_to) AS "routeTo",
                    e.entry_id AS "visitId", p.issued_disinfection_id AS "certificateId",
                    p.entry_id IS NOT NULL AS "hasVisitDraft"
                """ + JOINS + """
                LEFT JOIN LATERAL (
                    SELECT route_from, route_to FROM driver_travel_plan tp
                    WHERE tp.vehicle_id = e.vehicle_id AND tp.started_at <= e.attempted_at
                        AND (tp.ended_at IS NULL OR tp.ended_at > e.attempted_at)
                    ORDER BY tp.started_at DESC LIMIT 1
                ) plan ON TRUE
                WHERE r.recognition_id = :id AND r.facility_id = coalesce(:facility, r.facility_id)
                """, params);
        CertificateService.maskDriver(result);
        return result;
    }
}
