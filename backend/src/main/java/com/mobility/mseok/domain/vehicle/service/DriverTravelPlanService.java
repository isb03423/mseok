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
import com.mobility.mseok.domain.control.service.GpsRealtimeStream.GpsUpdated;
import com.mobility.mseok.domain.control.service.GpsTrackIngestService;
import com.mobility.mseok.domain.control.support.ControlSupport;
import com.mobility.mseok.domain.vehicle.dto.TravelPlanRequest;
import com.mobility.mseok.domain.vehicle.dto.TravelPlanResponse;
import com.mobility.mseok.domain.vehicle.service.DriverTravelPlanStream.TravelPlanChanged;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class DriverTravelPlanService {

    private final JdbcClient jdbc;
    private final Clock clock;
    private final ApplicationEventPublisher events;
    private final GpsTrackIngestService gpsTracks;

    @Transactional(readOnly = true)
    public List<TravelPlanResponse> activePlans(long driverId) {
        return jdbc.sql("""
                SELECT p.* FROM driver_travel_plan p JOIN vehicle v USING (vehicle_id)
                WHERE p.driver_id = :driver AND v.owner_user_id = :driver AND p.ended_at IS NULL
                ORDER BY p.started_at DESC
                """).param("driver", driverId).query(DriverTravelPlanService::mapPlan).list();
    }

    @Transactional(readOnly = true)
    public TravelPlanResponse current(long driverId, long vehicleId) {
        jdbc.sql("SELECT vehicle_id FROM vehicle WHERE vehicle_id = :vehicle AND owner_user_id = :driver")
                .param("vehicle", vehicleId).param("driver", driverId).query(Long.class).optional()
                .orElseThrow(() -> ControlSupport.notFound("본인 차량을 찾을 수 없습니다."));
        return jdbc.sql("""
                SELECT * FROM driver_travel_plan WHERE vehicle_id = :vehicle AND driver_id = :driver
                ORDER BY started_at DESC, plan_id DESC LIMIT 1
                """).param("vehicle", vehicleId).param("driver", driverId)
                .query(DriverTravelPlanService::mapPlan).optional()
                .orElse(new TravelPlanResponse(null, vehicleId, null, null, null, null, "NOT_STARTED", null, null));
    }

    @Transactional
    public TravelPlanResponse start(long driverId, long vehicleId, TravelPlanRequest request) {
        if (!"ACTIVE".equals(lockOwnedVehicle(driverId, vehicleId))) {
            throw ControlSupport.conflict("등록된 활성 차량만 운행을 시작할 수 있습니다.");
        }
        String from = request == null ? null : ControlSupport.trimToNull(request.routeFrom());
        String to = request == null ? null : ControlSupport.trimToNull(request.routeTo());
        if ((from == null) != (to == null)) {
            throw ControlSupport.invalidInput("출발지와 목적지는 함께 입력해 주세요.");
        }
        TravelPlanResponse active = jdbc.sql("""
                SELECT * FROM driver_travel_plan WHERE vehicle_id = :vehicle AND driver_id = :driver
                    AND ended_at IS NULL
                """).param("vehicle", vehicleId).param("driver", driverId)
                .query(DriverTravelPlanService::mapPlan).optional().orElse(null);
        if (active != null) {
            if (from == null || active.routeFrom() == null && active.routeTo() == null
                    || (Objects.equals(active.routeFrom(), from) && Objects.equals(active.routeTo(), to))) {
                return jdbc.sql("""
                        UPDATE driver_travel_plan SET auto_started = FALSE,
                            route_from = coalesce(route_from, :from), route_to = coalesce(route_to, :to)
                        WHERE plan_id = :plan RETURNING *
                        """).param("from", from).param("to", to)
                        .param("plan", active.planId()).query(DriverTravelPlanService::mapPlan).single();
            }
            throw ControlSupport.conflict("현재 운행을 종료한 후 새로운 이동경로를 등록해 주세요.");
        }
        TravelPlanResponse plan = jdbc.sql("""
                INSERT INTO driver_travel_plan (vehicle_id, driver_id, route_from, route_to, started_at)
                VALUES (:vehicle, :driver, :from, :to, :at) RETURNING *
                """).param("vehicle", vehicleId).param("driver", driverId).param("from", from).param("to", to)
                .param("at", now()).query(DriverTravelPlanService::mapPlan).single();
        events.publishEvent(new GpsUpdated(vehicleId));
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
                WHERE plan_id = :plan AND vehicle_id = :vehicle AND driver_id = :driver RETURNING *
                """).param("plan", planId).param("vehicle", vehicleId).param("driver", driverId).param("at", now())
                .query(DriverTravelPlanService::mapPlan).optional()
                .orElseThrow(() -> ControlSupport.notFound("이동경로를 찾을 수 없습니다."));
        events.publishEvent(new GpsUpdated(vehicleId));
        events.publishEvent(new TravelPlanChanged(driverId));
        return plan;
    }

    @Transactional
    public void linkEntry(long entryId, long vehicleId, OffsetDateTime at, boolean departure) {
        Long owner = jdbc.sql("SELECT owner_user_id FROM vehicle WHERE vehicle_id = :vehicle FOR UPDATE")
                .param("vehicle", vehicleId).query(Long.class).single();
        TravelPlanResponse plan = jdbc.sql("""
                SELECT * FROM driver_travel_plan WHERE vehicle_id = :vehicle AND started_at <= :at
                    AND (ended_at IS NULL OR ended_at > :at)
                ORDER BY started_at DESC, plan_id DESC LIMIT 1
                """).param("vehicle", vehicleId).param("at", at)
                .query(DriverTravelPlanService::mapPlan).optional().orElse(null);
        OffsetDateTime end = null;
        if (departure && plan != null && plan.arrivalEntryId() != null) {
            OffsetDateTime arrivalAt = jdbc.sql("SELECT attempted_at FROM vehicle_entry WHERE entry_id = :entry")
                    .param("entry", plan.arrivalEntryId()).query((rs, i) -> ControlSupport.toKst(rs, "attempted_at"))
                    .single();
            if (!at.isBefore(arrivalAt)) {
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
                    INSERT INTO driver_travel_plan (vehicle_id, driver_id, started_at, ended_at, auto_started)
                    VALUES (:vehicle, :driver, :at, :end, TRUE) RETURNING *
                    """).param("vehicle", vehicleId).param("driver", owner).param("at", at).param("end", end)
                    .query(DriverTravelPlanService::mapPlan).single();
        }
        String column = departure ? "departure_entry_id" : "arrival_entry_id";
        jdbc.sql("UPDATE driver_travel_plan SET " + column + " = :entry WHERE plan_id = :plan AND " + column
                + " IS NULL").param("entry", entryId).param("plan", plan.planId()).update();
        events.publishEvent(new GpsUpdated(vehicleId));
        events.publishEvent(new TravelPlanChanged(owner));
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
        events.publishEvent(new GpsUpdated(vehicleId));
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

    private static TravelPlanResponse mapPlan(ResultSet rs, int index) throws SQLException {
        OffsetDateTime ended = ControlSupport.toKst(rs, "ended_at");
        Long departure = ControlSupport.getNullableLong(rs, "departure_entry_id");
        Long arrival = ControlSupport.getNullableLong(rs, "arrival_entry_id");
        String status = ended != null ? "ENDED" : arrival != null ? "ARRIVED" : "DRIVING";
        return new TravelPlanResponse(rs.getLong("plan_id"), rs.getLong("vehicle_id"), rs.getString("route_from"),
                rs.getString("route_to"), ControlSupport.toKst(rs, "started_at"), ended, status, departure, arrival);
    }
}
