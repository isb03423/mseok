package com.mobility.mseok.domain.operations.service;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mobility.mseok.domain.operations.dto.OperationRequests.ArrivalDecision;
import com.mobility.mseok.domain.operations.dto.OperationRequests.ManualDecision;
import com.mobility.mseok.domain.operations.repository.OperationRepository;
import com.mobility.mseok.global.exception.BusinessException;
import com.mobility.mseok.global.exception.ErrorCode;
import com.mobility.mseok.global.response.PageInfo;
import com.mobility.mseok.global.security.FacilityAccess.Scope;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class LivestockVisitService {

    private final OperationRepository db;
    private final VisitCommandService visits;
    private final Clock clock;

    @Transactional(readOnly = true)
    public Map<String, Object> list(Scope actor, int page, int size) {
        Map<String, Object> params = Map.of("facility", actor.facilityId(), "offset", PageInfo.offset(page, size),
                "limit", size, "now", OffsetDateTime.now(clock));
        // 시설에서 나가는 기록은 도착 차량이 아니다.
        String where = " WHERE e.facility_id = :facility AND e.entry_direction = 'IN' ";
        // 한 운행에서 다시 인식되거나 다른 시설에 들른 차량도 경로가 보이도록 도착 시각의 운행을 찾는다.
        List<Map<String, Object>> items = db.list("""
                SELECT e.entry_id AS "visitId", e.attempted_at AS "arrivedAt", e.plate_no AS "plateNumber",
                    coalesce(d.vehicle_type, v.vehicle_type) AS "vehicleType", e.judgment,
                    e.judgment_reason AS "judgmentReason", d.disinfection_id AS "certificateId",
                    d.valid_until AS "validUntil", coalesce(d.route_from, p.route_from) AS "routeFrom",
                    dest.facility_name AS "routeTo", dest.facility_id AS "destinationFacilityId",
                    CASE WHEN d.disinfection_id IS NULL THEN '소독필증 없음'
                         WHEN d.used_at IS NOT NULL THEN '사용 완료'
                         WHEN d.destination_facility_id IS NULL THEN '목적지 미확인'
                         WHEN d.destination_facility_id <> e.facility_id THEN '목적지 불일치'
                         WHEN NOT dest.is_active OR dest.facility_type <> 'LIVESTOCK_FACILITY' THEN '운영 중단 시설'
                         WHEN d.valid_until <= :now THEN '소독필증 만료' END AS "approvalBlockedReason",
                    (d.used_at IS NOT NULL OR d.destination_facility_id <> e.facility_id) AS "decisionBlocked",
                    e.manual_decision AS "decision", e.manual_decision_reason AS "decisionReason",
                    e.manual_decided_at AS "decidedAt", e.entry_result AS "entryResult"
                FROM vehicle_entry e
                LEFT JOIN disinfection d ON d.disinfection_id = e.disinfection_id AND d.certificate_no IS NOT NULL
                LEFT JOIN vehicle v ON v.vehicle_id = e.vehicle_id
                LEFT JOIN LATERAL (
                    SELECT route_from, destination_facility_id FROM driver_travel_plan tp
                    WHERE tp.vehicle_id = e.vehicle_id AND tp.started_at <= e.attempted_at
                        AND (tp.ended_at IS NULL OR tp.ended_at > e.attempted_at)
                    ORDER BY tp.started_at DESC LIMIT 1
                ) p ON TRUE
                LEFT JOIN facility dest ON dest.facility_id = CASE WHEN d.disinfection_id IS NULL
                    THEN p.destination_facility_id ELSE d.destination_facility_id END
                """ + where + "ORDER BY e.attempted_at DESC, e.entry_id DESC OFFSET :offset LIMIT :limit", params);
        items.forEach(item -> {
            String entryResult = (String) item.remove("entryResult");
            boolean decisionBlocked = Boolean.TRUE.equals(item.remove("decisionBlocked"));
            boolean canDecide = !decisionBlocked && ArrivalDecisionPolicy.canDecide((String) item.get("decision"),
                    (String) item.get("judgment"), entryResult);
            item.put("canDecide", canDecide);
            item.put("canApprove", canDecide && item.get("approvalBlockedReason") == null);
        });
        long total = db.count("SELECT count(*) FROM vehicle_entry e" + where, params);
        return Map.of("items", items, "pageInfo", PageInfo.of(page, size, total));
    }

    @Transactional
    public Map<String, Object> decide(Scope actor, long visitId, ArrivalDecision request) {
        // 같은 방문의 동시 결정은 행 잠금으로 직렬화해 첫 결과만 남긴다.
        Map<String, Object> entry = visits.lockVisit(actor, visitId);
        ManualDecision decision = request.decision();
        Object decided = entry.get("manual_decision");
        if (decided != null) {
            // 응답을 놓친 재요청은 필증 만료 여부와 관계없이 저장된 결과를 받아야 한다.
            if (!decision.name().equals(decided)) {
                throw new BusinessException(ErrorCode.STATE_CONFLICT, "이미 수동 출입 판정이 기록되었습니다.");
            }
            return decisionResponse(visitId);
        }
        OffsetDateTime now = OffsetDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        DecisionCertificate certificate = decisionCertificate((Long) entry.get("disinfection_id"));
        if (certificate != null) {
            if (certificate.used()) {
                throw new BusinessException(ErrorCode.STATE_CONFLICT, "이미 사용 완료된 소독필증입니다.");
            }
            if (certificate.destinationId() != null && !Objects.equals(certificate.destinationId(), actor.facilityId())) {
                throw new BusinessException(ErrorCode.STATE_CONFLICT, "소독필증의 목적지가 담당 시설과 일치하지 않습니다.");
            }
        }
        ArrivalDecisionPolicy.validate((String) entry.get("judgment"), (String) entry.get("entry_result"),
                certificate == null ? null : certificate.validUntil(), now, decision, request.reason());
        boolean approved = decision == ManualDecision.APPROVED;
        if (approved) {
            // 승인과 필증 사용을 한 트랜잭션으로 처리한다. 다른 방문과 경합해도 한 번만 성공한다.
            int claimed = db.update("""
                    UPDATE disinfection SET used_at = :now
                    WHERE disinfection_id = :id AND destination_facility_id = :facility
                        AND EXISTS (SELECT 1 FROM facility WHERE facility_id = :facility AND is_active
                            AND facility_type = 'LIVESTOCK_FACILITY')
                        AND certificate_no IS NOT NULL AND used_at IS NULL AND valid_until > :now
                    """, Map.of("id", entry.get("disinfection_id"), "facility", actor.facilityId(), "now", now));
            if (claimed != 1) {
                throw new BusinessException(ErrorCode.STATE_CONFLICT, "필증 목적지가 다르거나 이미 사용한 소독필증입니다.");
            }
        }
        Map<String, Object> params = new HashMap<>();
        params.put("id", visitId);
        params.put("decision", decision.name());
        params.put("reason", approved ? null : request.reason().trim());
        params.put("actor", actor.userId());
        params.put("at", now);
        params.put("command", approved ? "OPEN" : "HOLD");
        // 진입 결과를 보고하는 장비가 없어 결정이 곧 진입 결과다. 결과 시각이 없으면 재소독 판정에서 빠진다.
        params.put("result", approved ? "ENTERED" : "NOT_ENTERED");
        // 수동 거절은 도착 판정을 보존하고 결정 시각에 별도 탐지로 등록한다.
        params.put("violation", approved ? null : "ENTRY_REJECTED");
        params.put("detectedAt", approved ? null : now);
        params.put("reviewStatus", approved ? "NONE" : "PENDING");
        db.update("""
                UPDATE vehicle_entry SET manual_decision = :decision, manual_decision_reason = :reason,
                    manual_decided_by = :actor, manual_decided_at = :at, gate_command = :command,
                    entry_result = :result, entry_result_at = :at,
                    violation_type = :violation, violation_detected_at = :detectedAt, review_status = :reviewStatus
                WHERE entry_id = :id
                """, params);
        if (approved) {
            visits.confirmTravelArrival(visitId);
            visits.notifyCertificateUsed(visitId, actor.facilityId(), (Long) entry.get("disinfection_id"));
        } else {
            visits.notifyViolation(visitId, actor.facilityId(), "진입 거절 차량",
                    "축산관계시설 관리자가 차량 진입을 거절했습니다. 탐지 내역을 확인해 주세요.");
        }
        return decisionResponse(visitId);
    }

    private DecisionCertificate decisionCertificate(Long disinfectionId) {
        if (disinfectionId == null) {
            return null;
        }
        return db.optional("""
                SELECT valid_until, destination_facility_id, used_at IS NOT NULL AS used
                FROM disinfection WHERE disinfection_id = :id AND certificate_no IS NOT NULL FOR UPDATE
                """, Map.of("id", disinfectionId), (rs, index) -> new DecisionCertificate(
                        rs.getObject("valid_until", OffsetDateTime.class),
                        rs.getObject("destination_facility_id", Long.class), rs.getBoolean("used")));
    }

    record DecisionCertificate(OffsetDateTime validUntil, Long destinationId, boolean used) {
    }

    private Map<String, Object> decisionResponse(long visitId) {
        return db.one("""
                SELECT entry_id AS "visitId", manual_decision AS "decision", manual_decision_reason AS "reason",
                    manual_decided_at AS "decidedAt", gate_command AS "gateCommand", entry_result AS "entryResult"
                FROM vehicle_entry WHERE entry_id = :id
                """, Map.of("id", visitId));
    }
}
