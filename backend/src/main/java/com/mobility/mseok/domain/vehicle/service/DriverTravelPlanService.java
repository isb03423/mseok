package com.mobility.mseok.domain.vehicle.service;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mobility.mseok.domain.control.service.GpsRealtimeStream.GpsUpdated;
import com.mobility.mseok.domain.control.support.ControlSupport;
import com.mobility.mseok.domain.vehicle.dto.TravelPlanRequest;
import com.mobility.mseok.domain.vehicle.dto.TravelPlanResponse;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class DriverTravelPlanService {

    private final JdbcClient jdbc;
    private final Clock clock;
    private final ApplicationEventPublisher events;

    @Transactional(readOnly = true)
    public List<TravelPlanResponse> activePlans(long driverId) {
        return jdbc.sql("""
                SELECT p.* FROM driver_travel_plan p JOIN vehicle v USING (vehicle_id)
                WHERE p.driver_id = :driver AND v.owner_user_id = :driver AND p.ended_at IS NULL
                ORDER BY p.started_at DESC
                """).param("driver", driverId).query(DriverTravelPlanService::mapPlan).list();
    }

    @Transactional
    public TravelPlanResponse start(long driverId, long vehicleId, TravelPlanRequest request) {
        if (!"ACTIVE".equals(lockOwnedVehicle(driverId, vehicleId))) {
            throw ControlSupport.conflict("등록된 활성 차량만 운행을 시작할 수 있습니다.");
        }
        String from = request.routeFrom().trim();
        String to = request.routeTo().trim();
        TravelPlanResponse active = jdbc.sql("""
                SELECT * FROM driver_travel_plan WHERE vehicle_id = :vehicle AND ended_at IS NULL
                """).param("vehicle", vehicleId).query(DriverTravelPlanService::mapPlan).optional().orElse(null);
        if (active != null) {
            if (active.routeFrom().equals(from) && active.routeTo().equals(to)) {
                return active;
            }
            throw ControlSupport.conflict("현재 운행을 종료한 후 새로운 이동경로를 등록해 주세요.");
        }
        TravelPlanResponse plan = jdbc.sql("""
                INSERT INTO driver_travel_plan (vehicle_id, driver_id, route_from, route_to, started_at)
                VALUES (:vehicle, :driver, :from, :to, :at) RETURNING *
                """).param("vehicle", vehicleId).param("driver", driverId).param("from", from).param("to", to)
                .param("at", now()).query(DriverTravelPlanService::mapPlan).single();
        events.publishEvent(new GpsUpdated(vehicleId));
        return plan;
    }

    @Transactional
    public TravelPlanResponse finish(long driverId, long vehicleId, long planId) {
        lockOwnedVehicle(driverId, vehicleId);
        TravelPlanResponse plan = jdbc.sql("""
                UPDATE driver_travel_plan SET ended_at = COALESCE(ended_at, greatest(started_at, :at))
                WHERE plan_id = :plan AND vehicle_id = :vehicle AND driver_id = :driver RETURNING *
                """).param("plan", planId).param("vehicle", vehicleId).param("driver", driverId).param("at", now())
                .query(DriverTravelPlanService::mapPlan).optional()
                .orElseThrow(() -> ControlSupport.notFound("이동경로를 찾을 수 없습니다."));
        events.publishEvent(new GpsUpdated(vehicleId));
        return plan;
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
        return new TravelPlanResponse(rs.getLong("plan_id"), rs.getLong("vehicle_id"), rs.getString("route_from"),
                rs.getString("route_to"), ControlSupport.toKst(rs, "started_at"), ControlSupport.toKst(rs, "ended_at"));
    }
}
