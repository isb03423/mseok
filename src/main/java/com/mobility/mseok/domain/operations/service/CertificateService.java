
package com.mobility.mseok.domain.operations.service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mobility.mseok.domain.auth.service.AuthCryptoSupport;
import com.mobility.mseok.domain.operations.dto.OperationRequests.Completion;
import com.mobility.mseok.domain.operations.repository.OperationRepository;
import com.mobility.mseok.domain.vehicle.PlateNumberNormalizer;
import com.mobility.mseok.global.exception.BusinessException;
import com.mobility.mseok.global.exception.ErrorCode;
import com.mobility.mseok.global.response.PageInfo;
import com.mobility.mseok.global.security.FacilityAccess.Scope;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class CertificateService {

    private static final String DETAIL_COLUMNS = """
            d.disinfection_id AS "certificateId", d.certificate_no AS "certificateNo", d.plate_no AS "plateNumber",
            coalesce(d.vehicle_type, v.vehicle_type) AS "vehicleType", f.facility_name AS "facilityName", f.region,
            d.completed_at AS "completedAt", d.valid_until AS "validUntil", d.disinfection_note AS "disinfectionNote",
            CASE WHEN d.valid_until > :now THEN 'VALID' ELSE 'EXPIRED' END AS status
            """;

    private static final String ISSUED_DETAIL_FIELDS = """
            coalesce(d.driver_name, u.user_name) AS driver_name,
            coalesce(d.driver_phone, u.phone) AS driver_phone,
            d.route_from AS "routeFrom", d.route_to AS "routeTo"
            """;

    private static final String HUB_ROWS = """
            SELECT e.entry_id AS "visitId", d.disinfection_id AS "disinfectionId", d.disinfection_id AS "certificateId",
                e.plate_no AS "plateNumber", coalesce(d.vehicle_type, p.vehicle_type, v.vehicle_type) AS "vehicleType",
                d.disinfection_id IS NOT NULL AS "disinfectionCompleted", d.certificate_at AS "issuedAt",
                d.certificate_no AS "certificateNo",
                CASE WHEN d.disinfection_id IS NULL THEN 'PENDING'
                     WHEN d.valid_until > :now THEN 'VALID' ELSE 'EXPIRED' END AS status
            """;

    private static final String HUB_FILTER = """
            FROM visit_disinfection_draft p JOIN vehicle_entry e USING (entry_id)
            LEFT JOIN disinfection d ON d.disinfection_id = p.issued_disinfection_id
            LEFT JOIN vehicle v ON v.vehicle_id = e.vehicle_id
            WHERE e.facility_id = coalesce(:facility, e.facility_id)
                AND coalesce(d.completed_at, e.attempted_at) >= coalesce(CAST(:from AS timestamptz), '-infinity')
                AND coalesce(d.completed_at, e.attempted_at) < coalesce(CAST(:to AS timestamptz), 'infinity')
                AND (:completed = 'ALL' OR (d.disinfection_id IS NOT NULL) = (:completed = 'Y'))
                AND e.plate_no = coalesce(:plate, e.plate_no)
            """;

    private final OperationRepository db;
    private final VisitCommandService visits;
    private final Clock clock;

    @Transactional
    public Map<String, Object> complete(Scope actor, long visitId, Completion request) {
        Map<String, Object> entry = visits.lockVisit(actor, visitId);
        long facility = (Long) entry.get("facility_id");
        db.one("""
                SELECT facility_id FROM facility WHERE facility_id = :id AND is_active AND facility_type =
                    'DISINFECTION_HUB'
                """,
                Map.of("id", facility));
        Map<String, Object> draft = db.one("SELECT * FROM visit_disinfection_draft WHERE entry_id = :id",
                Map.of("id", visitId));
        OffsetDateTime now = OffsetDateTime.now(clock);
        OffsetDateTime completed = request.completedAt().truncatedTo(ChronoUnit.MICROS);
        if (completed.isAfter(now) || completed.isBefore((OffsetDateTime) entry.get("attempted_at"))) {
            throw new BusinessException(ErrorCode.INVALID_INPUT, "소독 완료 시각이 방문 시각과 현재 시각 사이여야 합니다.");
        }
        Long existing = (Long) draft.get("issued_disinfection_id");
        if (existing != null) {
            Map<String, Object> saved = db.one(
                    """
                            SELECT completed_at, disinfection_note, route_from, route_to FROM disinfection
                                WHERE disinfection_id = :id
                            """,
                    Map.of("id", existing));
            if (!completed.isEqual((OffsetDateTime) saved.get("completed_at"))
                    || !java.util.Objects.equals(request.idempotencyKey(), draft.get("completion_key"))
                    || !java.util.Objects.equals(valueOr(request.disinfectionNote(), draft.get("disinfection_note")),
                            saved.get("disinfection_note"))
                    || !java.util.Objects.equals(valueOr(request.routeFrom(), draft.get("route_from")),
                            saved.get("route_from"))
                    || !java.util.Objects.equals(valueOr(request.routeTo(), draft.get("route_to")),
                            saved.get("route_to"))) {
                throw new BusinessException(ErrorCode.STATE_CONFLICT, "방문 건에 이미 다른 소독 완료 기록이 있습니다.");
            }
            return issuance(existing);
        }

        String number = UUID.randomUUID().toString().replace("-", "").substring(0, 30)
                .toUpperCase(java.util.Locale.ROOT);
        Map<String, Object> params = new HashMap<>();
        params.put("vehicle", entry.get("vehicle_id"));
        params.put("plate", entry.get("plate_no"));
        params.put("facility", facility);
        params.put("completed", completed);
        params.put("valid", completed.plusHours(visits.policyAt(completed).validityHours()));
        params.put("now", now);
        params.put("number", number);
        params.put("actor", actor.userId());
        params.put("type", draft.get("vehicle_type"));
        params.put("driverName", draft.get("driver_name"));
        params.put("driverPhone", draft.get("driver_phone"));
        params.put("note", valueOr(request.disinfectionNote(), draft.get("disinfection_note")));
        params.put("from", valueOr(request.routeFrom(), draft.get("route_from")));
        params.put("to", valueOr(request.routeTo(), draft.get("route_to")));
        Long id = db.optional(
                """
                        INSERT INTO disinfection (vehicle_id, plate_no, facility_id, completed_at, valid_until,
                            disinfection_note, certificate_no, certificate_at, driver_name, driver_phone,
                            route_from, route_to, confirmed_by, vehicle_type)
                        VALUES (:vehicle, :plate, :facility, :completed, :valid, :note, :number, :now,
                            coalesce(:driverName, (SELECT u.user_name FROM vehicle v
                                JOIN user_account u ON u.user_id = v.owner_user_id WHERE v.vehicle_id = :vehicle)),
                            coalesce(:driverPhone, (SELECT u.phone FROM vehicle v
                                JOIN user_account u ON u.user_id = v.owner_user_id WHERE v.vehicle_id = :vehicle)),
                            :from, :to, :actor,
                            coalesce(:type, (SELECT v.vehicle_type FROM vehicle v WHERE v.vehicle_id = :vehicle)))
                        ON CONFLICT (plate_no, facility_id, completed_at) DO NOTHING RETURNING disinfection_id
                        """,
                params, (rs, index) -> rs.getLong(1));
        if (id == null) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "같은 차량의 소독 완료 기록이 이미 있습니다.");
        }
        Map<String, Object> link = new HashMap<>();
        link.put("id", id);
        link.put("visitId", visitId);
        link.put("key", request.idempotencyKey());
        db.update("""
                UPDATE visit_disinfection_draft SET issued_disinfection_id = :id, completion_key = :key
                WHERE entry_id = :visitId
                """, link);
        return issuance(id);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> hubList(Long facility, LocalDate from, LocalDate to, String completed, String plate,
            int page, int size) {
        Map<String, Object> params = hubParams(facility, from, to, completed, plate);
        params.put("offset", PageInfo.offset(page, size));
        params.put("limit", size);
        long total = db.count("SELECT count(*) " + HUB_FILTER, params);
        List<Map<String, Object>> items = db.list(HUB_ROWS + HUB_FILTER
                + "ORDER BY coalesce(d.completed_at, e.attempted_at) DESC, e.entry_id DESC OFFSET :offset LIMIT :limit",
                params);
        Map<String, Object> summary = db.one(
                """
                        SELECT count(*) FILTER (WHERE completed_at >= :today AND completed_at < :tomorrow) AS
                            "todayCompletedCount",
                            count(*) FILTER (WHERE certificate_at >= :today AND certificate_at < :tomorrow)
                                AS "todayIssuedCount",
                            count(*) FILTER (WHERE completed_at >= :today AND completed_at < :tomorrow)
                                - count(*) FILTER (WHERE completed_at >= :yesterday AND completed_at < :today)
                                AS "todayCompletedDiff",
                            count(*) FILTER (WHERE certificate_at >= :today AND certificate_at < :tomorrow)
                                - count(*) FILTER (WHERE certificate_at >= :yesterday AND certificate_at <
                                    :today) AS "todayIssuedDiff",
                            count(*) FILTER (WHERE certificate_no IS NOT NULL AND valid_until > :now) AS
                                "validTotalCount",
                            count(*) FILTER (WHERE certificate_no IS NOT NULL AND valid_until > :now AND
                                valid_until <= :week)
                                AS "expiringIn7DaysCount"
                        FROM disinfection WHERE facility_id = coalesce(:facility, facility_id)
                        """,
                params);
        return Map.of("summary", summary, "items", items, "pageInfo", PageInfo.of(page, size, total));
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> export(Long facility, LocalDate from, LocalDate to, String completed,
            String plate) {
        Map<String, Object> params = hubParams(facility, from, to, completed, plate);
        List<Map<String, Object>> rows = db.list(HUB_ROWS + HUB_FILTER
                + "ORDER BY coalesce(d.completed_at, e.attempted_at) DESC, e.entry_id DESC LIMIT 10001", params);
        if (rows.size() > 10000) {
            throw new BusinessException(ErrorCode.INVALID_INPUT, "다운로드 범위를 10,000건 이하로 줄여 주세요.");
        }
        return rows;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> hubDetail(Long facility, long id) {
        // 담당 시설 발급 필증뿐 아니라 담당 시설 출입 판정에 연결된 타 시설 필증도 미리보기를 허용한다.
        Map<String, Object> result = db.one("SELECT " + DETAIL_COLUMNS + ", " + ISSUED_DETAIL_FIELDS + """
                FROM disinfection d JOIN facility f USING (facility_id) LEFT JOIN vehicle v USING (vehicle_id)
                LEFT JOIN user_account u ON u.user_id = v.owner_user_id
                WHERE d.disinfection_id = :id
                    AND (d.facility_id = coalesce(:facility, d.facility_id)
                        OR EXISTS (
                            SELECT 1 FROM vehicle_entry ve
                            WHERE ve.facility_id = :facility AND ve.disinfection_id = d.disinfection_id
                        ))
                    AND d.certificate_no IS NOT NULL
                """, detailParams(facility, id));
        maskDriver(result);
        OffsetDateTime start = (OffsetDateTime) result.remove("completedAt");
        OffsetDateTime end = (OffsetDateTime) result.get("validUntil");
        result.put("disinfectedAt", start);
        result.put("disinfectionCompleted", true);
        result.put("validFrom", start);
        result.put("validDays", ChronoUnit.HOURS.between(start, end) / 24.0);
        result.put("qrPayload", result.get("certificateNo"));
        return result;
    }

    @Transactional
    public Map<String, Object> reprint(Scope actor, long id, String reason) {
        db.one("""
                SELECT disinfection_id FROM disinfection
                WHERE disinfection_id = :id AND facility_id = coalesce(:facility, facility_id)
                    AND certificate_no IS NOT NULL FOR UPDATE
                """, detailParams(actor.facilityId(), id));
        Map<String, Object> details = hubDetail(actor.facilityId(), id);
        OffsetDateTime now = OffsetDateTime.now(clock);
        Map<String, Object> params = new HashMap<>();
        params.put("id", id);
        params.put("reason", reason);
        params.put("actor", actor.userId());
        params.put("now", now);
        db.update("""
                INSERT INTO certificate_reprint (disinfection_id, reason, actor_id, printed_at)
                VALUES (:id, :reason, :actor, :now)
                """, params);
        long count = db.count("SELECT count(*) FROM certificate_reprint WHERE disinfection_id = :id", params);
        return Map.of("certificateId", id, "certificateNo", details.get("certificateNo"), "reprintCount", count,
                "printedAt", now, "printPayload", details);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> driverList(long driver, Long vehicle, LocalDate from, LocalDate to, int page, int size) {
        checkDates(from, to);
        Map<String, Object> params = new HashMap<>();
        params.put("driver", driver);
        params.put("vehicle", vehicle);
        params.put("from", dayStart(from));
        params.put("to", dayStart(to == null ? null : to.plusDays(1)));
        params.put("now", OffsetDateTime.now(clock));
        params.put("offset", PageInfo.offset(page, size));
        params.put("limit", size);
        String where = """
                FROM disinfection d JOIN vehicle v USING (vehicle_id) JOIN facility f ON f.facility_id = d.facility_id
                WHERE v.owner_user_id = :driver AND d.certificate_no IS NOT NULL
                    AND v.vehicle_id = coalesce(:vehicle, v.vehicle_id)
                    AND d.completed_at >= coalesce(CAST(:from AS timestamptz), '-infinity') AND
                        d.completed_at < coalesce(CAST(:to AS timestamptz), 'infinity')
                """;
        long total = db.count("SELECT count(*) " + where, params);
        List<Map<String, Object>> items = db
                .list("SELECT " + DETAIL_COLUMNS + ", d.vehicle_id AS \"vehicleId\" " + where
                        + "ORDER BY d.completed_at DESC, d.disinfection_id DESC OFFSET :offset LIMIT :limit", params);
        items.forEach(item -> item.remove("disinfectionNote"));
        return Map.of("items", items, "pageInfo", PageInfo.of(page, size, total));
    }

    @Transactional(readOnly = true)
    public Map<String, Object> driverDetail(long driver, long id, boolean latest) {
        String condition = latest ? "v.vehicle_id = :id" : "d.disinfection_id = :id";
        Map<String, Object> result = db.one("SELECT " + DETAIL_COLUMNS + ", " + ISSUED_DETAIL_FIELDS + """
                FROM disinfection d JOIN vehicle v USING (vehicle_id) JOIN facility f ON f.facility_id = d.facility_id
                LEFT JOIN user_account u ON u.user_id = v.owner_user_id
                WHERE v.owner_user_id = :driver AND d.certificate_no IS NOT NULL AND
                """ + condition + " ORDER BY d.completed_at DESC, d.disinfection_id DESC LIMIT 1",
                Map.of("driver", driver, "id", id, "now", OffsetDateTime.now(clock)));
        maskDriver(result);
        return result;
    }

    // 상세와 인쇄·인식 응답에는 운전자 식별 정보의 마스킹을 유지한다.
    static void maskDriver(Map<String, Object> result) {
        String name = (String) result.remove("driver_name");
        String phone = (String) result.remove("driver_phone");
        String trimmedName = name == null ? null : name.trim();
        String digits = phone == null ? null : phone.replaceAll("[\\s-]", "");
        result.put("maskedDriverName",
                trimmedName == null || trimmedName.isEmpty()
                        ? null
                        : trimmedName.substring(0, trimmedName.offsetByCodePoints(0, 1)) + "**");
        result.put("maskedDriverPhone",
                digits == null || !digits.matches("[0-9]{10,11}") ? null : AuthCryptoSupport.maskPhone(digits));
    }

    private Map<String, Object> issuance(long id) {
        Map<String, Object> result = db.one("""
                SELECT disinfection_id AS "disinfectionId", disinfection_id AS "certificateId",
                    certificate_no AS "certificateNo", completed_at AS "completedAt", valid_until AS "validUntil"
                FROM disinfection WHERE disinfection_id = :id
                """, Map.of("id", id));
        result.put("qrPayload", result.get("certificateNo"));
        return result;
    }

    private Map<String, Object> hubParams(Long facility, LocalDate from, LocalDate to, String completed, String plate) {
        checkDates(from, to);
        if (!List.of("ALL", "Y", "N").contains(completed)) {
            throw new BusinessException(ErrorCode.INVALID_INPUT, "지원하지 않는 소독 완료 조건입니다.");
        }
        OffsetDateTime now = OffsetDateTime.now(clock);
        Map<String, Object> params = detailParams(facility, null);
        params.put("plate",
                plate == null || plate.isBlank() ? null : PlateNumberNormalizer.normalizeAndValidate(plate));
        params.put("completed", completed);
        params.put("from", dayStart(from));
        params.put("to", dayStart(to == null ? null : to.plusDays(1)));
        params.put("today", dayStart(now.toLocalDate()));
        params.put("tomorrow", dayStart(now.toLocalDate().plusDays(1)));
        params.put("yesterday", dayStart(now.toLocalDate().minusDays(1)));
        params.put("week", now.plusDays(7));
        return params;
    }

    private Map<String, Object> detailParams(Long facility, Long id) {
        Map<String, Object> params = new HashMap<>();
        params.put("facility", facility);
        params.put("id", id);
        params.put("now", OffsetDateTime.now(clock));
        return params;
    }

    private OffsetDateTime dayStart(LocalDate date) {
        return date == null ? null : date.atStartOfDay(clock.getZone()).toOffsetDateTime();
    }

    private static void checkDates(LocalDate from, LocalDate to) {
        if (from != null && to != null && from.isAfter(to)) {
            throw new BusinessException(ErrorCode.INVALID_INPUT, "시작일이 종료일보다 늦을 수 없습니다.");
        }
    }

    private static Object valueOr(String value, Object fallback) {
        return value == null ? fallback : value;
    }
}
