ALTER TABLE driver_travel_plan ADD COLUMN started_without_route BOOLEAN NOT NULL DEFAULT FALSE;

-- 출발지와 도착지가 비어 있는 자동 운행만 과거의 사전 경로 미선택으로 식별한다.
UPDATE driver_travel_plan
SET started_without_route = TRUE
WHERE auto_started AND route_from IS NULL AND destination_facility_id IS NULL;

-- 과거 발급 건은 거점 방문과 운행이 직접 연결된 경우에만 경로를 복원한다.
UPDATE driver_travel_plan p
SET route_from = f.facility_name, destination_facility_id = d.destination_facility_id
FROM disinfection d
JOIN vehicle_entry e ON e.entry_id = d.entry_id AND e.facility_id = d.facility_id
JOIN facility f ON f.facility_id = e.facility_id AND f.facility_type = 'DISINFECTION_HUB'
WHERE p.started_without_route AND p.departure_entry_id = e.entry_id AND p.vehicle_id = e.vehicle_id
    AND d.certificate_no IS NOT NULL AND d.destination_facility_id IS NOT NULL;
