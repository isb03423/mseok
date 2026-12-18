
package com.mobility.mseok.domain.operations.service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mobility.mseok.domain.operations.repository.OperationRepository;
import com.mobility.mseok.global.exception.BusinessException;
import com.mobility.mseok.global.exception.ErrorCode;
import com.mobility.mseok.global.response.PageInfo;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class RecognitionQueryService {

    private static final String EVENT_COLUMNS = """
            SELECT r.recognition_id AS "eventId", r.recognition_id AS "recognitionId",
                r.recognized_at AS "recognizedAt",
                coalesce(r.corrected_plate, r.recognized_plate) AS "plateNumber", r.result AS "recognitionStatus",
                r.confidence, coalesce(v.vehicle_type, p.vehicle_type) AS "vehicleCategory",
                coalesce(p.driver_name, u.user_name) AS driver_name,
                coalesce(p.driver_phone, u.phone) AS driver_phone,
                e.vehicle_id IS NOT NULL AS registered,
                CASE WHEN r.image_path LIKE 'https://%' THEN r.image_path END AS "snapshotUrl"
            """;

    private static final String JOINS = """
            FROM plate_recognition r
            LEFT JOIN vehicle_entry e ON e.recognition_id = coalesce(r.duplicate_of_id, r.recognition_id)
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

    public Map<String, Object> list(Long facility, LocalDate from, LocalDate to, String status,
            int page, int size) {
        if ((from != null && to != null && from.isAfter(to))
                || !Set.of("ALL", "COMPLETED", "IN_PROGRESS", "RECOGNITION_ERROR").contains(status)) {
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }
        Map<String, Object> params = new HashMap<>();
        params.put("facility", facility);
        params.put("from", from == null ? null : from.atStartOfDay(clock.getZone()).toOffsetDateTime());
        params.put("to", to == null ? null : to.plusDays(1).atStartOfDay(clock.getZone()).toOffsetDateTime());
        params.put("status", status);
        params.put("offset", PageInfo.offset(page, size));
        params.put("limit", size);
        String filters = JOINS
                + """
                        WHERE r.facility_id = coalesce(:facility, r.facility_id)
                            AND r.recognized_at >= coalesce(CAST(:from AS timestamptz), '-infinity') AND
                                r.recognized_at < coalesce(CAST(:to AS timestamptz), 'infinity')
                            AND (:status = 'ALL'
                                OR (:status = 'RECOGNITION_ERROR' AND r.result <> 'SUCCESS' AND
                                    r.corrected_plate IS NULL)
                                OR (:status = 'COMPLETED' AND p.issued_disinfection_id IS NOT NULL)
                                OR (:status = 'IN_PROGRESS' AND p.issued_disinfection_id IS NULL
                                    AND (r.result = 'SUCCESS' OR r.corrected_plate IS NOT NULL)))
                        """;
        return Map.of("items", db.list("""
                SELECT r.recognition_id AS "recognitionId", e.entry_id AS "visitId", r.recognized_at AS "recognizedAt",
                    coalesce(r.corrected_plate, r.recognized_plate) AS "plateNumber",
                    coalesce(v.vehicle_type, p.vehicle_type) AS "vehicleType",
                    e.vehicle_id IS NOT NULL AS registered,
                    CASE WHEN p.issued_disinfection_id IS NOT NULL OR e.disinfection_id IS NOT NULL
                         THEN 'CONFIRMED' ELSE 'UNCONFIRMED' END AS "disinfectionStatus",
                    CASE WHEN p.issued_disinfection_id IS NOT NULL THEN 'COMPLETED'
                         WHEN r.result <> 'SUCCESS' AND r.corrected_plate IS NULL THEN 'RECOGNITION_ERROR'
                         ELSE 'IN_PROGRESS' END AS "processResult"
                """ + filters + "ORDER BY r.recognized_at DESC, r.recognition_id DESC OFFSET :offset LIMIT :limit",
                params),
                "pageInfo", PageInfo.of(page, size, db.count("SELECT count(*) " + filters, params)));
    }

    public Map<String, Object> detail(Long facility, long id) {
        Map<String, Object> params = new HashMap<>();
        params.put("id", id);
        params.put("facility", facility);
        Map<String, Object> result = db.one("""
                SELECT r.recognition_id AS "recognitionId", r.recognized_at AS "recognizedAt",
                    r.recognized_plate AS "recognizedPlate", r.corrected_plate AS "correctedPlate",
                    r.confidence, r.result, CASE WHEN r.image_path LIKE 'https://%' THEN r.image_path END AS "imageUrl",
                    coalesce(v.vehicle_type, p.vehicle_type) AS "vehicleCategory",
                    coalesce(p.driver_name, u.user_name) AS driver_name,
                    coalesce(p.driver_phone, u.phone) AS driver_phone,
                    e.entry_id AS "visitId", p.issued_disinfection_id AS "certificateId",
                    p.entry_id IS NOT NULL AS "hasVisitDraft"
                """ + JOINS + """
                WHERE r.recognition_id = :id AND r.facility_id = coalesce(:facility, r.facility_id)
                """, params);
        CertificateService.maskDriver(result);
        return result;
    }
}
