
package com.mobility.mseok.domain.operations.service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mobility.mseok.domain.auth.service.AuthCryptoSupport;
import com.mobility.mseok.domain.control.support.ControlClock;
import com.mobility.mseok.domain.operations.dto.OperationRequests.Completion;
import com.mobility.mseok.domain.operations.repository.OperationRepository;
import com.mobility.mseok.domain.operations.service.VisitCommandService.PlannedRoute;
import com.mobility.mseok.domain.vehicle.PlateNumberNormalizer;
import com.mobility.mseok.domain.vehicle.service.DriverTravelPlanStream.CertificateIssued;
import com.mobility.mseok.domain.vehicle.service.DriverTravelPlanStream.TravelPlanChanged;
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
            d.disinfection_zone_type AS "disinfectionZoneType", d.region_name AS "regionName",
            d.facility_address AS "facilityAddress",
            CASE WHEN d.used_at IS NOT NULL THEN 'USED'
                 WHEN d.valid_until > :now THEN 'VALID' ELSE 'EXPIRED' END AS status
            """;

    private static final String ISSUED_DETAIL_FIELDS = """
            coalesce(d.driver_name, u.user_name) AS driver_name,
            coalesce(d.driver_phone, u.phone) AS driver_phone,
            d.route_from AS "routeFrom", d.destination_facility_id AS "destinationFacilityId",
            dest.facility_name AS "routeTo"
            """;

    private final OperationRepository db;
    private final VisitCommandService visits;
    private final Clock clock;
    private final ApplicationEventPublisher events;

    @Transactional(readOnly = true)
    public List<Map<String, Object>> destinations() {
        return db.list("""
                SELECT facility_id AS "facilityId", facility_name AS "facilityName", region, address
                FROM facility WHERE facility_type = 'LIVESTOCK_FACILITY' AND is_active
                ORDER BY facility_name, facility_id
                """, Map.of());
    }

    @Transactional
    public Map<String, Object> complete(Scope actor, long visitId, Completion request) {
        Map<String, Object> entry = visits.lockVisitWithFacility(actor, visitId);
        long facility = (Long) entry.get("facility_id");
        // 발급 뒤 시설 주소가 바뀌어도 발급 당시의 소독지역을 유지한다.
        Map<String, Object> hub = db.one("""
                SELECT facility_name, coalesce(nullif(trim(address), ''), region) AS location
                FROM facility WHERE facility_id = :id AND is_active AND facility_type = 'DISINFECTION_HUB'
                """,
                Map.of("id", facility));
        OffsetDateTime now = OffsetDateTime.now(clock);
        OffsetDateTime completed = request.completedAt().truncatedTo(ChronoUnit.MICROS);
        if (completed.isAfter(now) || completed.isBefore((OffsetDateTime) entry.get("attempted_at"))) {
            throw new BusinessException(ErrorCode.INVALID_INPUT, "소독 완료 시각이 방문 시각과 현재 시각 사이여야 합니다.");
        }
        String requestedPlate = request.plateNumber() == null
                ? null
                : PlateNumberNormalizer.normalizeAndValidate(request.plateNumber());
        String requestedDriverName = trimToNull(request.driverName());
        String requestedDriverPhone = trimToNull(request.driverPhone());
        String requestedVehicleType = trimToNull(request.vehicleType());
        String requestedRouteFrom = trimToNull(request.routeFrom());
        Long requestedDestination = request.destinationFacilityId();
        String requestedNote = trimToNull(request.disinfectionNote());
        String requestedZoneType = trimToNull(request.disinfectionZoneType());
        String requestedRegionName = trimToNull(request.regionName());
        boolean otherSelected = requestedZoneType != null && List.of(requestedZoneType.split(", ")).contains("기타");
        if (otherSelected && (requestedRegionName == null || requestedRegionName.isBlank())) {
            throw new BusinessException(ErrorCode.INVALID_INPUT, "기타 소독지역 내용을 입력해 주세요.");
        }
        if (!otherSelected && requestedRegionName != null) {
            throw new BusinessException(ErrorCode.INVALID_INPUT, "기타 소독지역을 선택한 경우에만 지역명을 입력할 수 있습니다.");
        }
        List<Map<String, Object>> savedRows = db.list("""
                SELECT disinfection_id, plate_no, completed_at, disinfection_note, route_from, destination_facility_id,
                    driver_name, driver_phone, vehicle_type, completion_key, disinfection_zone_type, region_name
                FROM disinfection WHERE entry_id = :id
                """, Map.of("id", visitId));
        if (!savedRows.isEmpty()) {
            Map<String, Object> saved = savedRows.getFirst();
            VehicleDefaults defaults = vehicleDefaults((Long) entry.get("vehicle_id"));
            String expectedType = valueOr(requestedVehicleType, defaults.vehicleType());
            if (!completed.isEqual((OffsetDateTime) saved.get("completed_at"))
                    || !Objects.equals(request.idempotencyKey(), saved.get("completion_key"))
                    || (requestedPlate != null && !requestedPlate.equals(saved.get("plate_no")))
                    || !Objects.equals(requestedNote, saved.get("disinfection_note"))
                    || !Objects.equals(requestedZoneType, saved.get("disinfection_zone_type"))
                    || !Objects.equals(requestedRegionName, saved.get("region_name"))
                    || (requestedRouteFrom != null && !requestedRouteFrom.equals(saved.get("route_from")))
                    || (requestedDestination != null
                            && !requestedDestination.equals(saved.get("destination_facility_id")))
                    || !Objects.equals(valueOr(requestedDriverName, defaults.driverName()), saved.get("driver_name"))
                    || !Objects.equals(valueOr(requestedDriverPhone, defaults.driverPhone()),
                            saved.get("driver_phone"))
                    || !Objects.equals(expectedType, saved.get("vehicle_type"))) {
                throw new BusinessException(ErrorCode.STATE_CONFLICT, "방문 건에 이미 다른 소독 완료 기록이 있습니다.");
            }
            return issuance((Long) saved.get("disinfection_id"));
        }
        if (requestedPlate != null) {
            visits.applyCorrection(entry, actor, requestedPlate);
            entry = visits.lockVisit(actor, visitId);
        }
        if (entry.get("plate_no") == null) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "차량번호를 확인한 후 소독필증을 발급해 주세요.");
        }
        if (entry.get("vehicle_id") == null && !"APPROVED".equals(entry.get("manual_decision"))) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "미등록 차량의 진입 승인 후 소독필증을 발급해 주세요.");
        }
        if ("REJECTED".equals(entry.get("manual_decision")) || "NOT_ENTERED".equals(entry.get("entry_result"))) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "진입이 거부된 방문의 소독필증을 발급할 수 없습니다.");
        }

        PlannedRoute plan = visits.plannedRouteAtVisit(visitId);
        Long destination = requestedDestination != null ? requestedDestination : plan.destinationFacilityId();
        if (destination == null || db.optional("""
                SELECT facility_id FROM facility WHERE facility_id = :id
                    AND facility_type = 'LIVESTOCK_FACILITY' AND is_active FOR SHARE
                """, Map.of("id", destination), (rs, i) -> rs.getLong(1)) == null) {
            throw new BusinessException(ErrorCode.INVALID_INPUT, "운영 중인 축산관계시설을 도착지로 선택해 주세요.");
        }
        VehicleDefaults defaults = vehicleDefaults((Long) entry.get("vehicle_id"));
        String number = nextCertificateNumber(facility, now);
        Map<String, Object> params = new HashMap<>();
        params.put("entryId", visitId);
        params.put("completionKey", request.idempotencyKey());
        params.put("vehicle", entry.get("vehicle_id"));
        params.put("plate", entry.get("plate_no"));
        params.put("facility", facility);
        params.put("completed", completed);
        params.put("valid", completed.plusHours(visits.policyAt(completed).validityHours()));
        params.put("now", now);
        params.put("number", number);
        params.put("actor", actor.userId());
        params.put("type", valueOr(requestedVehicleType, defaults.vehicleType()));
        params.put("driverName", valueOr(requestedDriverName, defaults.driverName()));
        params.put("driverPhone", valueOr(requestedDriverPhone, defaults.driverPhone()));
        params.put("note", requestedNote);
        params.put("zoneType", requestedZoneType);
        params.put("regionName", requestedRegionName);
        params.put("facilityAddress", hub.get("location"));
        String hubName = (String) hub.get("facility_name");
        String origin = plan.startedWithoutRoute() ? valueOr(plan.from(), hubName) : plan.from();
        params.put("from", valueOr(requestedRouteFrom, origin));
        params.put("to", destination);
        Long id = db.optional(
                """
                        INSERT INTO disinfection (entry_id, completion_key, vehicle_id, plate_no, facility_id,
                            completed_at, valid_until, disinfection_note, certificate_no, certificate_at,
                            driver_name, driver_phone, route_from, destination_facility_id, confirmed_by, vehicle_type,
                            disinfection_zone_type, region_name, facility_address)
                        VALUES (:entryId, :completionKey, :vehicle, :plate, :facility, :completed, :valid, :note,
                            :number, :now, :driverName, :driverPhone, :from, :to, :actor, :type,
                            :zoneType, :regionName, :facilityAddress)
                        ON CONFLICT (plate_no, facility_id, completed_at) DO NOTHING RETURNING disinfection_id
                        """,
                params, (rs, index) -> rs.getLong(1));
        if (id == null) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "같은 차량의 소독 완료 기록이 이미 있습니다.");
        }
        if (plan.startedWithoutRoute()) {
            // 운전자가 먼저 경로를 저장했거나 앞선 발급에서 채운 값은 덮어쓰지 않는다.
            Long driverId = db.optional("""
                    UPDATE driver_travel_plan
                    SET route_from = coalesce(route_from, :from),
                        destination_facility_id = coalesce(destination_facility_id, :to)
                    WHERE plan_id = :plan AND started_without_route
                        AND (route_from IS NULL OR destination_facility_id IS NULL)
                    RETURNING driver_id
                    """, Map.of("from", hubName, "to", destination, "plan", plan.id()), (rs, i) -> rs.getLong(1));
            if (driverId != null) {
                events.publishEvent(new TravelPlanChanged(driverId));
            }
        }
        if (defaults.ownerId() != null) {
            events.publishEvent(new CertificateIssued(defaults.ownerId()));
        }
        return issuance(id);
    }

    private String nextCertificateNumber(long facility, OffsetDateTime issuedAt) {
        LocalDate date = issuedAt.withOffsetSameInstant(ControlClock.KST_OFFSET).toLocalDate();
        // 시설별 일자 순번을 발급 트랜잭션 안에서 원자적으로 증가시킨다.
        Integer sequence = db.optional("""
                INSERT INTO certificate_issue_counter (facility_id, issue_date, last_number)
                VALUES (:facility, :date, 1)
                ON CONFLICT (facility_id, issue_date) DO UPDATE
                    SET last_number = certificate_issue_counter.last_number + 1
                    WHERE certificate_issue_counter.last_number < 999999
                RETURNING last_number
                """, Map.of("facility", facility, "date", date), (rs, index) -> rs.getInt(1));
        if (sequence == null) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "해당 시설의 일일 소독필증 발급 한도에 도달했습니다.");
        }
        return String.format(Locale.ROOT, "%d%s%06d", facility, date.format(DateTimeFormatter.BASIC_ISO_DATE),
                sequence);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> hubDetail(Long facility, long id) {
        // 담당 시설 발급 필증뿐 아니라 담당 시설 출입 판정에 연결된 타 시설 필증도 미리보기를 허용한다.
        Map<String, Object> result = db.one("SELECT " + DETAIL_COLUMNS + ", " + ISSUED_DETAIL_FIELDS + """
                FROM disinfection d JOIN facility f USING (facility_id) LEFT JOIN vehicle v USING (vehicle_id)
                LEFT JOIN facility dest ON dest.facility_id = d.destination_facility_id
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
    public Map<String, Object> driverDetail(long driver, long id) {
        Map<String, Object> result = db.one("SELECT " + DETAIL_COLUMNS + ", " + ISSUED_DETAIL_FIELDS + """
                FROM disinfection d JOIN vehicle v USING (vehicle_id) JOIN facility f ON f.facility_id = d.facility_id
                LEFT JOIN facility dest ON dest.facility_id = d.destination_facility_id
                LEFT JOIN user_account u ON u.user_id = v.owner_user_id
                WHERE v.owner_user_id = :driver AND d.certificate_no IS NOT NULL AND d.disinfection_id = :id
                """,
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
                SELECT d.disinfection_id AS "disinfectionId", d.disinfection_id AS "certificateId",
                    certificate_no AS "certificateNo", completed_at AS "completedAt", valid_until AS "validUntil",
                    d.destination_facility_id AS "destinationFacilityId", dest.facility_name AS "routeTo",
                    d.disinfection_zone_type AS "disinfectionZoneType", d.region_name AS "regionName",
                    d.facility_address AS "facilityAddress"
                FROM disinfection d LEFT JOIN facility dest ON dest.facility_id = d.destination_facility_id
                WHERE d.disinfection_id = :id
                """, Map.of("id", id));
        result.put("qrPayload", result.get("certificateNo"));
        return result;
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

    private VehicleDefaults vehicleDefaults(Long vehicleId) {
        if (vehicleId == null) {
            return new VehicleDefaults(null, null, null, null);
        }
        VehicleDefaults found = db.optional("""
                SELECT v.vehicle_type, u.user_name, u.phone, v.owner_user_id
                FROM vehicle v LEFT JOIN user_account u ON u.user_id = v.owner_user_id
                WHERE v.vehicle_id = :id
                """, Map.of("id", vehicleId),
                (rs, index) -> new VehicleDefaults(rs.getString(1), rs.getString(2), rs.getString(3),
                        rs.getObject(4, Long.class)));
        return found == null ? new VehicleDefaults(null, null, null, null) : found;
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String valueOr(String value, String fallback) {
        return value == null ? fallback : value;
    }

    private record VehicleDefaults(String vehicleType, String driverName, String driverPhone, Long ownerId) {
    }
}
