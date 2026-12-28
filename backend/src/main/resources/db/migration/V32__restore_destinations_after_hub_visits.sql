-- 목적지 승인 전에 거점 인식으로 새 구간이 시작되면서 누락된 목적지를 복원한다.
WITH RECURSIVE carried_destinations AS (
    SELECT plan_id, vehicle_id, driver_id, destination_facility_id, auto_closed_by_entry_id, arrival_entry_id
    FROM driver_travel_plan WHERE destination_facility_id IS NOT NULL
    UNION ALL
    SELECT next.plan_id, next.vehicle_id, next.driver_id, previous.destination_facility_id,
           next.auto_closed_by_entry_id, next.arrival_entry_id
    FROM carried_destinations previous
    JOIN driver_travel_plan next ON next.departure_entry_id = previous.auto_closed_by_entry_id
        AND next.vehicle_id = previous.vehicle_id AND next.driver_id = previous.driver_id
        AND next.plan_id > previous.plan_id
    LEFT JOIN vehicle_entry arrival ON arrival.entry_id = previous.arrival_entry_id
    WHERE next.destination_facility_id IS NULL AND next.auto_started
        AND (arrival.manual_decision = 'APPROVED' AND arrival.entry_result = 'ENTERED'
            AND arrival.facility_id = previous.destination_facility_id) IS NOT TRUE
)
UPDATE driver_travel_plan p SET destination_facility_id = carried.destination_facility_id
FROM carried_destinations carried
WHERE p.plan_id = carried.plan_id AND p.destination_facility_id IS NULL;
