package com.mobility.mseok.domain.vehicle.service;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mobility.mseok.domain.control.dto.GpsTrackIngestRequest;
import com.mobility.mseok.domain.control.dto.GpsTrackIngestResponse;
import com.mobility.mseok.domain.control.service.GpsTrackIngestService;
import com.mobility.mseok.domain.control.support.ControlSupport;
import com.mobility.mseok.domain.facility.entity.Facility;
import com.mobility.mseok.domain.facility.enums.FacilityType;
import com.mobility.mseok.domain.facility.repository.FacilityRepository;
import com.mobility.mseok.domain.vehicle.dto.TravelFacilitiesResponse;
import com.mobility.mseok.domain.vehicle.dto.TravelPlanRequest;
import com.mobility.mseok.domain.vehicle.dto.TravelPlanResponse;
import com.mobility.mseok.domain.vehicle.service.DriverTravelPlanStream.TravelPlanChanged;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class DriverTravelPlanService {

    // 번호판 인식만으로도 도착 기록이 생기므로 실제 승인과 해당 필증의 사용까지 확인한다.
    private static final String PLAN_QUERY = """
            SELECT p.*, dest.facility_name AS route_to, approved.facility_name AS next_origin
            FROM driver_travel_plan p
            LEFT JOIN facility dest ON dest.facility_id = p.destination_facility_id
            LEFT JOIN LATERAL (
                SELECT f.facility_name
                FROM vehicle_entry e
                JOIN disinfection d ON d.disinfection_id = e.disinfection_id
                JOIN facility f ON f.facility_id = e.facility_id
                WHERE p.ended_at IS NULL AND e.vehicle_id = p.vehicle_id AND e.entry_id = p.arrival_entry_id
                    AND e.attempted_at >= p.started_at AND e.facility_id = d.destination_facility_id
                    AND f.facility_type = 'LIVESTOCK_FACILITY'
                    AND e.manual_decision = 'APPROVED' AND e.entry_result = 'ENTERED' AND d.used_at IS NOT NULL
            ) approved ON TRUE
            """;

    private final JdbcClient jdbc;
    private final Clock clock;
    private final ApplicationEventPublisher events;
    private final GpsTrackIngestService gpsTracks;
    private final FacilityRepository facilities;

    @Transactional(readOnly = true)
    public TravelFacilitiesResponse facilities() {
        return new TravelFacilitiesResponse(choices(FacilityType.DISINFECTION_HUB),
                choices(FacilityType.LIVESTOCK_FACILITY));
    }

    @Transactional(readOnly = true)
    public List<TravelPlanResponse> activePlans(long driverId) {
        return jdbc.sql(PLAN_QUERY + """
                JOIN vehicle v ON v.vehicle_id = p.vehicle_id
                WHERE p.driver_id = :driver AND v.owner_user_id = :driver AND p.ended_at IS NULL
                ORDER BY p.started_at DESC
                """).param("driver", driverId)
                .query((rs, i) -> mapPlan(rs, rs.getString("next_origin") != null)).list();
    }

    @Transactional(readOnly = true)
    public TravelPlanResponse current(long driverId, long vehicleId) {
        jdbc.sql("SELECT vehicle_id FROM vehicle WHERE vehicle_id = :vehicle AND owner_user_id = :driver")
                .param("vehicle", vehicleId).param("driver", driverId).query(Long.class).optional()
                .orElseThrow(() -> ControlSupport.notFound("본인 차량을 찾을 수 없습니다."));
        return jdbc.sql(PLAN_QUERY + """
                WHERE p.vehicle_id = :vehicle AND p.driver_id = :driver
                ORDER BY started_at DESC, plan_id DESC LIMIT 1
                """).param("vehicle", vehicleId).param("driver", driverId)
                .query((rs, i) -> mapPlan(rs, rs.getString("next_origin") != null)).optional()
                .orElse(new TravelPlanResponse(null, vehicleId, null, null, null, null,
                        "NOT_STARTED", null, null, null, false, false));
    }

    @Transactional
    public TravelPlanResponse start(long driverId, long vehicleId, TravelPlanRequest request) {
        String from = activeFacilityName(request.originFacilityId(), FacilityType.DISINFECTION_HUB,
                "출발지는 운영 중인 거점소독시설을 선택해 주세요.");
        activeFacilityName(request.destinationFacilityId(), FacilityType.LIVESTOCK_FACILITY,
                "도착지는 운영 중인 축산관계시설을 선택해 주세요.");
        long to = request.destinationFacilityId();
        if (!"ACTIVE".equals(lockOwnedVehicle(driverId, vehicleId))) {
            throw ControlSupport.conflict("등록된 활성 차량만 운행을 시작할 수 있습니다.");
        }
        TravelPlanResponse active = jdbc.sql("""
                SELECT p.*, dest.facility_name AS route_to FROM driver_travel_plan p
                LEFT JOIN facility dest ON dest.facility_id = p.destination_facility_id
                WHERE p.vehicle_id = :vehicle AND p.driver_id = :driver
                    AND ended_at IS NULL
                """).param("vehicle", vehicleId).param("driver", driverId)
                .query(DriverTravelPlanService::mapPlan).optional().orElse(null);
        if (active != null) {
            if (active.routeFrom() == null && active.destinationFacilityId() == null
                    || (Objects.equals(active.routeFrom(), from) && Objects.equals(active.destinationFacilityId(), to))) {
                return jdbc.sql("""
                        UPDATE driver_travel_plan SET auto_started = FALSE,
                            route_from = coalesce(route_from, :from), destination_facility_id = :to
                        WHERE plan_id = :plan RETURNING *,
                            (SELECT facility_name FROM facility WHERE facility_id = destination_facility_id) AS route_to
                        """).param("from", from).param("to", to)
                        .param("plan", active.planId()).query(DriverTravelPlanService::mapPlan).single();
            }
            throw ControlSupport.conflict("현재 운행을 종료한 후 새로운 이동경로를 등록해 주세요.");
        }
        return insertPlan(driverId, vehicleId, from, to, now());
    }

    @Transactional
    public TravelPlanResponse startNext(long driverId, long vehicleId, long planId, long destinationFacilityId) {
        if (!"ACTIVE".equals(lockOwnedVehicle(driverId, vehicleId))) {
            throw ControlSupport.conflict("등록된 활성 차량만 다음 운행을 시작할 수 있습니다.");
        }
        String origin = jdbc.sql(PLAN_QUERY + """
                WHERE p.plan_id = :plan AND p.vehicle_id = :vehicle AND p.driver_id = :driver
                    AND p.ended_at IS NULL AND approved.facility_name IS NOT NULL
                FOR UPDATE OF p
                """).param("plan", planId).param("vehicle", vehicleId).param("driver", driverId)
                .query((rs, i) -> rs.getString("next_origin")).optional()
                .orElseThrow(() -> ControlSupport.conflict("진입 승인으로 필증을 사용한 운행에서만 다음 도착지를 선택할 수 있습니다."));
        activeFacilityName(destinationFacilityId, FacilityType.LIVESTOCK_FACILITY,
                "도착지는 운영 중인 축산관계시설을 선택해 주세요.");
        // 이전 운행이 끝나는 시각에 다음 운행을 바로 시작한다.
        OffsetDateTime boundary = jdbc.sql("""
                UPDATE driver_travel_plan SET ended_at = greatest(started_at, :at), auto_started = FALSE
                WHERE plan_id = :plan RETURNING ended_at
                """).param("at", now()).param("plan", planId)
                .query((rs, i) -> ControlSupport.toKst(rs, "ended_at")).single();
        return insertPlan(driverId, vehicleId, origin, destinationFacilityId, boundary);
    }

    private TravelPlanResponse insertPlan(long driverId, long vehicleId, String from, long to,
            OffsetDateTime startedAt) {
        TravelPlanResponse plan = jdbc.sql("""
                INSERT INTO driver_travel_plan (vehicle_id, driver_id, route_from, destination_facility_id, started_at)
                VALUES (:vehicle, :driver, :from, :to, :at) RETURNING *,
                            (SELECT facility_name FROM facility WHERE facility_id = destination_facility_id) AS route_to
                """).param("vehicle", vehicleId).param("driver", driverId).param("from", from).param("to", to)
                .param("at", startedAt).query(DriverTravelPlanService::mapPlan).single();
        events.publishEvent(new TravelPlanChanged(driverId));
        return plan;
    }

    @Transactional
    public GpsTrackIngestResponse recordGps(long driverId, long planId, GpsTrackIngestRequest request) {
        // 운행 종료와 위치 저장을 차량 단위로 직렬화한다.
        lockOwnedVehicle(driverId, request.vehicleId());
        boolean active = jdbc.sql("""
                SELECT EXISTS(SELECT 1 FROM driver_travel_plan WHERE plan_id = :plan AND vehicle_id = :vehicle
                    AND driver_id = :driver AND ended_at IS NULL AND started_at <= :recordedAt)
                """).param("plan", planId).param("vehicle", request.vehicleId()).param("driver", driverId)
                .param("recordedAt", request.recordedAt()).query(Boolean.class).single();
        if (!active) {
            throw ControlSupport.conflict("운행 중인 차량의 위치만 등록할 수 있습니다.");
        }
        return gpsTracks.ingest(request);
    }

    @Transactional
    public TravelPlanResponse finish(long driverId, long vehicleId, long planId) {
        lockOwnedVehicle(driverId, vehicleId);
        TravelPlanResponse plan = jdbc.sql("""
                UPDATE driver_travel_plan SET ended_at = COALESCE(ended_at, greatest(started_at, :at)),
                    auto_started = FALSE, auto_closed_by_entry_id = NULL, end_before_auto_close = NULL
                WHERE plan_id = :plan AND vehicle_id = :vehicle AND driver_id = :driver RETURNING *,
                            (SELECT facility_name FROM facility WHERE facility_id = destination_facility_id) AS route_to
                """).param("plan", planId).param("vehicle", vehicleId).param("driver", driverId).param("at", now())
                .query(DriverTravelPlanService::mapPlan).optional()
                .orElseThrow(() -> ControlSupport.notFound("이동경로를 찾을 수 없습니다."));
        events.publishEvent(new TravelPlanChanged(driverId));
        return plan;
    }

    @Transactional
    public void linkEntry(long entryId, long vehicleId, OffsetDateTime at, boolean departure) {
        Long owner = jdbc.sql("SELECT owner_user_id FROM vehicle WHERE vehicle_id = :vehicle FOR UPDATE")
                .param("vehicle", vehicleId).query(Long.class).single();
        TravelPlanResponse plan = jdbc.sql("""
                SELECT p.*, dest.facility_name AS route_to FROM driver_travel_plan p
                LEFT JOIN facility dest ON dest.facility_id = p.destination_facility_id
                WHERE p.vehicle_id = :vehicle AND started_at <= :at
                    AND (ended_at IS NULL OR ended_at > :at)
                ORDER BY started_at DESC, plan_id DESC LIMIT 1
                """).param("vehicle", vehicleId).param("at", at)
                .query(DriverTravelPlanService::mapPlan).optional().orElse(null);
        OffsetDateTime end = null;
        Long remainingDestination = null;
        if (departure && plan != null && plan.arrivalEntryId() != null) {
            Arrival arrival = jdbc.sql("""
                    SELECT attempted_at, facility_id,
                        coalesce(manual_decision = 'APPROVED' AND entry_result = 'ENTERED', false) AS approved
                    FROM vehicle_entry WHERE entry_id = :entry
                    """).param("entry", plan.arrivalEntryId()).query((rs, i) -> new Arrival(
                            ControlSupport.toKst(rs, "attempted_at"), rs.getLong("facility_id"),
                            rs.getBoolean("approved"))).single();
            if (!at.isBefore(arrival.at())) {
                // 목적지에서 승인받기 전에는 거점 인식으로 운행을 나누더라도 같은 목적지를 유지한다.
                if (!arrival.approved() || !Objects.equals(plan.destinationFacilityId(), arrival.facilityId())) {
                    remainingDestination = plan.destinationFacilityId();
                }
                end = plan.endedAt();
                jdbc.sql("""
                        UPDATE driver_travel_plan SET ended_at = :at, end_before_auto_close = ended_at,
                            auto_closed_by_entry_id = :entry WHERE plan_id = :plan
                        """).param("at", at).param("entry", entryId).param("plan", plan.planId()).update();
                plan = null;
            }
        }
        if (plan == null) {
            // 지연 수신된 인식 이벤트는 다음 운행의 시작 시각을 넘기지 않는다.
            if (end == null) {
                end = jdbc.sql("""
                        SELECT started_at FROM driver_travel_plan WHERE vehicle_id = :vehicle AND started_at > :at
                        ORDER BY started_at LIMIT 1
                        """).param("vehicle", vehicleId).param("at", at)
                        .query((rs, i) -> ControlSupport.toKst(rs, "started_at"))
                        .optional().orElse(null);
            }
            plan = jdbc.sql("""
                    INSERT INTO driver_travel_plan (vehicle_id, driver_id, started_at, ended_at, auto_started,
                        destination_facility_id, started_without_route)
                    VALUES (:vehicle, :driver, :at, :end, TRUE, :destination, :withoutRoute) RETURNING *,
                            (SELECT facility_name FROM facility WHERE facility_id = destination_facility_id) AS route_to
                    """).param("vehicle", vehicleId).param("driver", owner).param("at", at).param("end", end)
                    // 이어받은 목적지가 있으면 이미 사전 경로가 있던 운행이다.
                    .param("destination", remainingDestination).param("withoutRoute", remainingDestination == null)
                    .query(DriverTravelPlanService::mapPlan).single();
        }
        String column = departure ? "departure_entry_id" : "arrival_entry_id";
        jdbc.sql("UPDATE driver_travel_plan SET " + column + " = :entry WHERE plan_id = :plan AND " + column
                + " IS NULL").param("entry", entryId).param("plan", plan.planId()).update();
        events.publishEvent(new TravelPlanChanged(owner));
    }

    // 같은 운행의 앞선 오인식·거절 기록 대신 실제로 승인된 도착 건을 연결한다.
    @Transactional
    public void confirmArrival(long entryId) {
        jdbc.sql("""
                UPDATE driver_travel_plan p SET arrival_entry_id = e.entry_id
                FROM vehicle_entry e
                WHERE e.entry_id = :id AND p.vehicle_id = e.vehicle_id AND p.started_at <= e.attempted_at
                    AND p.ended_at IS NULL AND e.manual_decision = 'APPROVED' AND e.entry_result = 'ENTERED'
                RETURNING p.driver_id
                """).param("id", entryId).query(Long.class).optional()
                .ifPresent(driverId -> events.publishEvent(new TravelPlanChanged(driverId)));
    }

    @Transactional
    public void lockVehicles(Long firstVehicle, Long secondVehicle) {
        List<Long> ids = java.util.stream.Stream.of(firstVehicle, secondVehicle).filter(Objects::nonNull)
                .distinct().sorted().toList();
        if (!ids.isEmpty()) {
            jdbc.sql("SELECT vehicle_id FROM vehicle WHERE vehicle_id IN (:ids) ORDER BY vehicle_id FOR UPDATE")
                    .param("ids", ids).query(Long.class).list();
        }
    }

    @Transactional
    public void unlinkEntry(long entryId, long vehicleId) {
        List<Long> affected = jdbc.sql("""
                UPDATE driver_travel_plan SET
                    departure_entry_id = CASE WHEN departure_entry_id = :entry THEN NULL ELSE departure_entry_id END,
                    arrival_entry_id = CASE WHEN arrival_entry_id = :entry THEN NULL ELSE arrival_entry_id END
                WHERE vehicle_id = :vehicle AND (departure_entry_id = :entry OR arrival_entry_id = :entry)
                RETURNING plan_id
                """).param("entry", entryId).param("vehicle", vehicleId).query(Long.class).list();
        if (!affected.isEmpty()) {
            int removed = jdbc.sql("""
                    DELETE FROM driver_travel_plan WHERE plan_id IN (:ids) AND auto_started
                        AND departure_entry_id IS NULL AND arrival_entry_id IS NULL
                    """).param("ids", affected).update();
            if (removed > 0) {
                // 오인식으로 새 운행이 만들어져 자동 종료된 이전 운행만 복원한다.
                jdbc.sql("""
                        UPDATE driver_travel_plan previous SET ended_at = least(previous.end_before_auto_close,
                            (SELECT min(p.started_at) FROM driver_travel_plan p WHERE p.vehicle_id = previous.vehicle_id
                                AND (p.started_at, p.plan_id) > (previous.started_at, previous.plan_id))),
                            auto_closed_by_entry_id = NULL, end_before_auto_close = NULL
                        WHERE previous.auto_closed_by_entry_id = :entry AND previous.vehicle_id = :vehicle
                        """).param("entry", entryId).param("vehicle", vehicleId).update();
            }
            Long owner = jdbc.sql("SELECT owner_user_id FROM vehicle WHERE vehicle_id = :vehicle")
                    .param("vehicle", vehicleId).query(Long.class).single();
            events.publishEvent(new TravelPlanChanged(owner));
        }
    }

    private List<TravelFacilitiesResponse.Choice> choices(FacilityType type) {
        return facilities.findAllByFacilityTypeAndActiveTrueOrderByFacilityNameAscFacilityIdAsc(type).stream()
                .map(facility -> new TravelFacilitiesResponse.Choice(facility.getFacilityId(),
                        facility.getFacilityName(), facility.getRegion()))
                .toList();
    }

    private String activeFacilityName(long facilityId, FacilityType type, String message) {
        return facilities.findById(facilityId)
                .filter(Facility::isActive)
                .filter(facility -> facility.getFacilityType() == type)
                .map(Facility::getFacilityName)
                .orElseThrow(() -> ControlSupport.invalidInput(message));
    }

    private String lockOwnedVehicle(long driverId, long vehicleId) {
        return jdbc.sql("""
                SELECT status FROM vehicle WHERE vehicle_id = :vehicle AND owner_user_id = :driver FOR UPDATE
                """).param("vehicle", vehicleId).param("driver", driverId).query(String.class).optional()
                .orElseThrow(() -> ControlSupport.notFound("본인 차량을 찾을 수 없습니다."));
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }

    private record Arrival(OffsetDateTime at, long facilityId, boolean approved) {
    }

    private static TravelPlanResponse mapPlan(ResultSet rs, int index) throws SQLException {
        return mapPlan(rs, false);
    }

    private static TravelPlanResponse mapPlan(ResultSet rs, boolean canSelectDestination) throws SQLException {
        OffsetDateTime ended = ControlSupport.toKst(rs, "ended_at");
        Long departure = ControlSupport.getNullableLong(rs, "departure_entry_id");
        Long arrival = ControlSupport.getNullableLong(rs, "arrival_entry_id");
        String status = ended != null ? "ENDED" : arrival != null ? "ARRIVED" : "DRIVING";
        return new TravelPlanResponse(rs.getLong("plan_id"), rs.getLong("vehicle_id"), rs.getString("route_from"),
                rs.getString("route_to"), ControlSupport.toKst(rs, "started_at"), ended, status, departure, arrival,
                ControlSupport.getNullableLong(rs, "destination_facility_id"), canSelectDestination,
                rs.getBoolean("started_without_route"));
    }
}
