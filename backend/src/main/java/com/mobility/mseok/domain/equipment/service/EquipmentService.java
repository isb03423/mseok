
package com.mobility.mseok.domain.equipment.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mobility.mseok.domain.control.dto.NotificationListResponse;
import com.mobility.mseok.domain.control.service.NotificationCreatedEvent;
import com.mobility.mseok.domain.control.support.ControlClock;
import com.mobility.mseok.domain.equipment.dto.EquipmentRequests.Inspection;
import com.mobility.mseok.domain.equipment.dto.EquipmentRequests.Maintenance;
import com.mobility.mseok.domain.equipment.dto.EquipmentRequests.Metric;
import com.mobility.mseok.domain.equipment.dto.EquipmentRequests.PredictionStatus;
import com.mobility.mseok.domain.equipment.dto.EquipmentRequests.Telemetry;
import com.mobility.mseok.domain.operations.repository.OperationRepository;
import com.mobility.mseok.domain.operations.service.FieldServiceClient;
import com.mobility.mseok.global.exception.BusinessException;
import com.mobility.mseok.global.exception.ErrorCode;
import com.mobility.mseok.global.response.PageInfo;
import com.mobility.mseok.global.security.FacilityAccess.Scope;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class EquipmentService {

    private static final Duration MAX_TELEMETRY_RANGE = Duration.ofDays(31);
    private static final long MAX_TELEMETRY_BUCKETS = 1_500;

    private static final String EQUIPMENT_VIEW = """
            SELECT e.equipment_id AS "equipmentId", e.equipment_name AS name, e.installed_at AS "installedAt",
                e.operating_hours AS "operatingHours", e.facility_id AS "facilityId",
                CASE WHEN t.operating_status = 'NORMAL' AND t.threshold_exceeded THEN 'WARNING'
                     ELSE coalesce(t.operating_status, 'UNKNOWN') END AS "currentStatus",
                t.temperature_c AS "waterTempC", t.pressure_mpa AS "sprayPressureMpa",
                t.chemical_remain_pct AS "chemicalRemainPct", t.flow_rate_lpm AS "sprayFlowLpm",
                t.measured_at AS "measuredAt", e.temperature_min_c AS "temperatureMinC",
                e.pressure_min_mpa AS "pressureMinMpa", e.chemical_min_pct AS "chemicalMinPct",
                e.flow_min_lpm AS "flowMinLpm", p.predicted_status AS "predictedStatus",
                p.predicted_failure_date AS "predictedFailureDate", p.remaining_life_days AS "remainingDays",
                p.risk_level AS "riskLevel", i.next_inspection AS "scheduledInspectionDate"
            FROM equipment e LEFT JOIN LATERAL (
                SELECT * FROM equipment_telemetry t WHERE t.equipment_id = e.equipment_id
                ORDER BY t.measured_at DESC LIMIT 1
            ) t ON true
            LEFT JOIN equipment_prediction_snapshot p ON p.equipment_id = e.equipment_id
                AND p.telemetry_through = t.measured_at
            LEFT JOIN LATERAL (
                SELECT min(scheduled_date) AS next_inspection FROM equipment_inspection_plan i
                WHERE i.equipment_id = e.equipment_id AND i.status = 'SCHEDULED' AND i.scheduled_date >= :today
            ) i ON true
            """;

    private final OperationRepository db;
    private final FieldServiceClient field;
    private final Clock clock;
    private final ApplicationEventPublisher eventPublisher;

    @Transactional
    public Map<String, Object> ingest(long id, Telemetry request) {
        Map<String, Object> equipment = db.one("SELECT * FROM equipment WHERE equipment_id = :id FOR UPDATE",
                Map.of("id", id));
        OffsetDateTime received = OffsetDateTime.now(clock);
        OffsetDateTime measured = request.measuredAt().truncatedTo(ChronoUnit.MICROS);
        if (measured.isAfter(received)) {
            throw new BusinessException(ErrorCode.INVALID_INPUT, "미래의 계측값은 등록할 수 없습니다.");
        }
        Map<String, Object> params = Map.of("id", id, "at", measured, "temperature", request.temperatureC(),
                "pressure", request.pressureMpa(), "chemical", request.chemicalRemainPct(), "flow",
                request.flowRateLpm(),
                "status", request.operatingStatus().name(), "received", received, "exceeded",
                belowThreshold(equipment, request));
        OffsetDateTime replay = db.optional("""
                SELECT received_at FROM equipment_telemetry WHERE equipment_id = :id AND measured_at = :at
                    AND temperature_c = :temperature AND pressure_mpa = :pressure
                    AND chemical_remain_pct = :chemical AND flow_rate_lpm = :flow AND operating_status = :status
                """, params, (rs, index) -> rs.getObject(1, OffsetDateTime.class));
        if (replay != null) {
            return Map.of("receivedAt", replay.atZoneSameInstant(clock.getZone()).toOffsetDateTime(), "alertTriggered",
                    false);
        }
        Map<String, Object> previous = db.list("""
                SELECT measured_at, (operating_status IN ('WARNING','FAULT') OR threshold_exceeded) AS alert
                FROM equipment_telemetry WHERE equipment_id = :id ORDER BY measured_at DESC LIMIT 1
                """, params).stream().findFirst().orElse(Map.of());
        int inserted = db.update("""
                INSERT INTO equipment_telemetry (equipment_id, measured_at, temperature_c, pressure_mpa,
                    chemical_remain_pct, flow_rate_lpm, operating_status, received_at, threshold_exceeded)
                VALUES (:id, :at, :temperature, :pressure, :chemical, :flow, :status, :received, :exceeded)
                ON CONFLICT (equipment_id, measured_at) DO NOTHING
                """, params);
        if (inserted == 0) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "같은 계측 시각에 다른 센서값이 저장되어 있습니다.");
        }
        boolean abnormal = Boolean.TRUE.equals(params.get("exceeded"))
                || "WARNING".equals(params.get("status")) || "FAULT".equals(params.get("status"));
        boolean alert = abnormal && !Boolean.TRUE.equals(previous.get("alert"))
                && (previous.isEmpty() || measured.isAfter((OffsetDateTime) previous.get("measured_at")));
        if (alert) {
            long facilityId = ((Number) equipment.get("facility_id")).longValue();
            String severity = "FAULT".equals(params.get("status")) ? "CRITICAL" : "WARNING";
            String title = "설비 상태 확인 요청";
            String message = "설비 센서와 운전 상태를 확인해 주세요.";
            OffsetDateTime createdAt = received.withOffsetSameInstant(ControlClock.KST_OFFSET);
            long notificationId = ((Number) db.one(
                    """
                            INSERT INTO notification (facility_id, category, severity, title, message,
                                target_type, target_id, created_at)
                            VALUES (:facility, 'EQUIPMENT', :severity, :title, :message,
                                'EQUIPMENT', :id, :now)
                            RETURNING notification_id
                            """,
                    Map.of("facility", facilityId, "severity", severity, "title", title, "message", message,
                            "id", id, "now", createdAt))
                    .get("notification_id")).longValue();
            eventPublisher.publishEvent(new NotificationCreatedEvent(
                    facilityId,
                    new NotificationListResponse.Item(
                            notificationId, "EQUIPMENT", severity, title, message, "EQUIPMENT", id, false, createdAt)));
        }
        return Map.of("receivedAt", received, "alertTriggered", alert);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> monitoring(Long facility) {
        List<Map<String, Object>> equipments = equipmentRows(facility);
        Map<String, Object> latest = equipments.stream().filter(e -> e.get("measuredAt") != null)
                .max(java.util.Comparator.comparing(e -> (OffsetDateTime) e.get("measuredAt"))).orElse(Map.of());
        Map<String, Object> sensors = new LinkedHashMap<>();
        for (String key : List.of("waterTempC", "sprayPressureMpa", "chemicalRemainPct", "sprayFlowLpm")) {
            sensors.put(key, latest.get(key));
        }
        Map<String, Object> thresholds = new LinkedHashMap<>();
        for (String key : List.of("temperatureMinC", "pressureMinMpa", "chemicalMinPct", "flowMinLpm")) {
            thresholds.put(key, latest.get(key));
        }
        sensors.put("thresholds", thresholds);
        Map<String, Object> params = scopeParams(facility);
        return Map.of("kpi", currentCounts(equipments),
                "realtimeSensors", sensors, "equipments", equipments, "recentAlerts",
                db.list("""
                        SELECT notification_id AS "notificationId", severity, title, message,
                            target_id AS "targetId", created_at AS "createdAt"
                        FROM notification WHERE category = 'EQUIPMENT' AND facility_id = coalesce(:facility,
                            facility_id)
                        ORDER BY created_at DESC, notification_id DESC LIMIT 10
                        """,
                        params));
    }

    @Transactional(readOnly = true)
    public Map<String, Object> telemetry(Long facility, long id, Metric metric, OffsetDateTime from, OffsetDateTime to,
            String interval) {
        Duration range = Duration.between(from, to);
        if (!range.isPositive() || range.compareTo(MAX_TELEMETRY_RANGE) > 0) {
            throw new BusinessException(ErrorCode.INVALID_INPUT, "조회 기간은 최대 31일입니다.");
        }
        Map<String, Object> info = equipment(facility, id);
        String column = switch (metric) {
            case TEMP -> "temperature_c";
            case PRESSURE -> "pressure_mpa";
            case CHEMICAL -> "chemical_remain_pct";
            case FLOW -> "flow_rate_lpm";
        };
        long bucketSeconds = switch (interval) {
            case "1m", "PT1M" -> 60;
            case "5m", "PT5M" -> 300;
            case "15m", "PT15M" -> 900;
            case "1h", "PT1H" -> 3600;
            case "1d", "P1D" -> 86400;
            default -> throw new BusinessException(ErrorCode.INVALID_INPUT, "지원하지 않는 센서 기록 집계 간격입니다.");
        };
        if (range.compareTo(Duration.ofSeconds(bucketSeconds * MAX_TELEMETRY_BUCKETS)) > 0) {
            throw new BusinessException(ErrorCode.INVALID_INPUT, "조회 기간을 줄이거나 더 긴 집계 간격을 선택해 주세요.");
        }
        return Map.of("equipmentInfo", info, "series", db.list("""
                SELECT date_bin(make_interval(secs => :interval), measured_at, CAST(:from AS timestamptz)) AS timestamp,
                    avg(%s) AS value FROM equipment_telemetry
                WHERE equipment_id = :id AND measured_at >= :from AND measured_at < :to
                GROUP BY timestamp ORDER BY timestamp
                """.formatted(column), Map.of("id", id, "from", from, "to", to, "interval", bucketSeconds)));
    }

    @Transactional(readOnly = true)
    public Map<String, Object> predictive(Long facility, PredictionStatus status) {
        List<Map<String, Object>> rows = equipmentRows(facility);
        List<Map<String, Object>> items = rows.stream().map(this::predictionSummary).toList();
        long predicted = items.stream().filter(row -> "PREDICTED_FAILURE".equals(row.get("predictedStatus"))).count();
        return Map.of("kpi", Map.of("totalCount", rows.size(), "normalCount", countStatus(rows, "NORMAL"),
                "warningCount", countStatus(rows, "WARNING"), "predictedFailureCount", predicted),
                "items", items.stream().filter(row -> status == PredictionStatus.ALL
                        || status.name().equals(row.get("predictedStatus") == null
                                ? row.get("currentStatus")
                                : row.get("predictedStatus")))
                        .toList());
    }

    public Map<String, Object> prediction(Long facility, long id, LocalDate from, LocalDate to) {
        if (from != null && to != null && from.isAfter(to)) {
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }
        Map<String, Object> info = equipment(facility, id);
        Map<String, Object> params = new HashMap<>();
        params.put("id", id);
        params.put("from", from == null ? null : from.atStartOfDay(clock.getZone()).toOffsetDateTime());
        params.put("to", to == null ? null : to.plusDays(1).atStartOfDay(clock.getZone()).toOffsetDateTime());
        List<Map<String, Object>> window = db.list("""
                SELECT measured_at AS "measuredAt", temperature_c AS "temperatureC", pressure_mpa AS "pressureMpa",
                    chemical_remain_pct AS "chemicalRemainPct", flow_rate_lpm AS "flowRateLpm",
                    operating_status AS "operatingStatus" FROM (
                    SELECT * FROM equipment_telemetry WHERE equipment_id = :id
                        AND measured_at >= coalesce(CAST(:from AS timestamptz), '-infinity')
                        AND measured_at < coalesce(CAST(:to AS timestamptz), 'infinity')
                    ORDER BY measured_at DESC LIMIT 500
                ) sub ORDER BY measured_at
                """, params);
        if (window.isEmpty() || info.get("operatingHours") == null) {
            throw new BusinessException(ErrorCode.FIELD_SERVICE_UNAVAILABLE, "예측에 필요한 설비 운영 정보가 부족합니다.");
        }
        Map<String, Object> result = new LinkedHashMap<>(field.predict(id,
                Map.of("telemetryWindow", window, "operatingHours", info.get("operatingHours"))));
        Object trend = result.remove("healthScoreSeries");
        result.putIfAbsent("healthTrend", Map.of("actual", List.of(), "predicted", trend == null ? List.of() : trend));
        if (from == null && to == null) {
            cachePrediction(id, (OffsetDateTime) window.getLast().get("measuredAt"), result);
        }
        result.put("equipment", info);
        return result;
    }

    @Transactional
    public Map<String, Object> inspection(Scope actor, long id, Inspection request) {
        equipment(actor.facilityId(), id);
        Map<String, Object> params = new HashMap<>();
        params.put("id", id);
        params.put("date", request.scheduledDate());
        params.put("name", request.assigneeName());
        params.put("note", request.note());
        params.put("actor", actor.userId());
        return db.one("""
                INSERT INTO equipment_inspection_plan (equipment_id, scheduled_date, assignee_name, note, created_by)
                VALUES (:id, :date, :name, :note, :actor)
                RETURNING plan_id AS "planId", equipment_id AS "equipmentId", scheduled_date AS "scheduledDate", status
                """, params);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> maintenanceList(Long facility, long id, int page, int size) {
        equipment(facility, id);
        Map<String, Object> params = Map.of("id", id, "offset", PageInfo.offset(page, size), "limit", size);
        return Map.of("items", db.list("""
                SELECT maintenance_id AS "maintenanceId", performed_date AS "performedDate",
                    work_description AS "workDescription", result
                FROM equipment_maintenance WHERE equipment_id = :id ORDER BY performed_date DESC, maintenance_id DESC
                OFFSET :offset LIMIT :limit
                """, params), "pageInfo", PageInfo.of(page, size,
                db.count("SELECT count(*) FROM equipment_maintenance WHERE equipment_id = :id", params)));
    }

    @Transactional
    public Map<String, Object> maintenance(Scope actor, long id, Maintenance request) {
        equipment(actor.facilityId(), id);
        return db.one("""
                INSERT INTO equipment_maintenance (equipment_id, performed_date, work_description, result, created_by)
                VALUES (:id, :date, :work, :result, :actor)
                RETURNING maintenance_id AS "maintenanceId", performed_date AS "performedDate",
                    work_description AS "workDescription", result
                """, Map.of("id", id, "date", request.performedDate(), "work", request.workDescription(),
                "result", request.result(), "actor", actor.userId()));
    }

    @Transactional(readOnly = true)
    public Map<String, Long> statusSummary(Long facility) {
        return currentCounts(equipmentRows(facility));
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> equipmentRows(Long facility) {
        return db.list(
                EQUIPMENT_VIEW + "WHERE e.facility_id = coalesce(:facility, e.facility_id) ORDER BY e.equipment_id",
                scopeParams(facility));
    }

    private Map<String, Object> equipment(Long facility, long id) {
        Map<String, Object> params = scopeParams(facility);
        params.put("id", id);
        return db.one(
                EQUIPMENT_VIEW + "WHERE e.equipment_id = :id AND e.facility_id = coalesce(:facility, e.facility_id)",
                params);
    }

    private Map<String, Object> predictionSummary(Map<String, Object> row) {
        Map<String, Object> item = new LinkedHashMap<>();
        for (String key : List.of("equipmentId", "name", "currentStatus", "predictedStatus",
                "scheduledInspectionDate", "predictedFailureDate", "remainingDays", "riskLevel")) {
            item.put(key, row.get(key));
        }
        return item;
    }

    private void cachePrediction(long id, OffsetDateTime measured, Map<String, Object> result) {
        Object status = result.get("predictedStatus");
        if (!(status instanceof String code) || !List.of("NORMAL", "WARNING", "PREDICTED_FAILURE").contains(code)) {
            throw new BusinessException(ErrorCode.FIELD_SERVICE_UNAVAILABLE, "예측 결과의 상태 값이 올바르지 않습니다.");
        }
        Map<String, Object> params = new HashMap<>();
        params.put("id", id);
        params.put("measured", measured);
        params.put("status", code);
        params.put("days", result.get("remainingLifeDays"));
        params.put("risk", result.get("riskLevel"));
        params.put("now", OffsetDateTime.now(clock));
        try {
            Object date = result.get("predictedFailureDate");
            params.put("date", date == null ? null : LocalDate.parse(date.toString()));
        } catch (java.time.format.DateTimeParseException exception) {
            throw new BusinessException(ErrorCode.FIELD_SERVICE_UNAVAILABLE, "예측 결과의 날짜 값이 올바르지 않습니다.");
        }
        db.update(
                """
                        INSERT INTO equipment_prediction_snapshot (equipment_id, telemetry_through, predicted_status,
                            predicted_failure_date, remaining_life_days, risk_level, calculated_at)
                        VALUES (:id, :measured, :status, :date, :days, :risk, :now)
                        ON CONFLICT (equipment_id) DO UPDATE SET telemetry_through = excluded.telemetry_through,
                            predicted_status = excluded.predicted_status,
                                predicted_failure_date = excluded.predicted_failure_date,
                            remaining_life_days = excluded.remaining_life_days, risk_level = excluded.risk_level,
                            calculated_at = excluded.calculated_at
                        WHERE equipment_prediction_snapshot.telemetry_through <= excluded.telemetry_through
                        """,
                params);
    }

    private Map<String, Object> scopeParams(Long facility) {
        Map<String, Object> params = new HashMap<>();
        params.put("facility", facility);
        params.put("today", LocalDate.now(clock));
        return params;
    }

    private static Map<String, Long> currentCounts(List<Map<String, Object>> equipment) {
        return Map.of("totalCount", (long) equipment.size(), "normalCount", countStatus(equipment, "NORMAL"),
                "warningCount", countStatus(equipment, "WARNING"), "faultCount", countStatus(equipment, "FAULT"));
    }

    private static long countStatus(List<Map<String, Object>> list, String status) {
        return list.stream().filter(item -> status.equals(item.get("currentStatus"))).count();
    }

    private static boolean belowThreshold(Map<String, Object> equipment, Telemetry request) {
        return below(request.temperatureC(), equipment.get("temperature_min_c"))
                || below(request.pressureMpa(), equipment.get("pressure_min_mpa"))
                || below(request.chemicalRemainPct(), equipment.get("chemical_min_pct"))
                || below(request.flowRateLpm(), equipment.get("flow_min_lpm"));
    }

    private static boolean below(BigDecimal value, Object threshold) {
        return threshold instanceof BigDecimal minimum && value.compareTo(minimum) < 0;
    }
}
