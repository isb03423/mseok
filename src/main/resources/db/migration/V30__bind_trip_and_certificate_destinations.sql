-- 동명 시설과 미확인 목적지는 연결하지 않는다. 목적지 없는 필증은 승인할 수 없다.
ALTER TABLE driver_travel_plan ADD COLUMN destination_facility_id BIGINT REFERENCES facility(facility_id);
ALTER TABLE disinfection
    ADD COLUMN destination_facility_id BIGINT REFERENCES facility(facility_id),
    ADD COLUMN used_at TIMESTAMPTZ;

CREATE TEMP TABLE unique_livestock_destinations ON COMMIT DROP AS
SELECT btrim(facility_name) AS name, min(facility_id) AS id
FROM facility WHERE facility_type = 'LIVESTOCK_FACILITY' AND btrim(facility_name) <> ''
GROUP BY btrim(facility_name) HAVING count(*) = 1;

UPDATE driver_travel_plan p SET destination_facility_id = f.id
FROM unique_livestock_destinations f WHERE btrim(p.route_to) = f.name;
UPDATE disinfection d SET destination_facility_id = f.id
FROM unique_livestock_destinations f WHERE btrim(d.route_to) = f.name;

-- 승인 이력이 있는 필증은 최초 승인 시각을 기록해 재사용을 막는다.
UPDATE disinfection d SET used_at = approved.first_use
FROM (
    SELECT e.disinfection_id, min(coalesce(e.manual_decided_at, e.entry_result_at, e.attempted_at)) AS first_use
    FROM vehicle_entry e JOIN facility f ON f.facility_id = e.facility_id
    WHERE f.facility_type = 'LIVESTOCK_FACILITY' AND e.manual_decision = 'APPROVED'
      AND e.disinfection_id IS NOT NULL
    GROUP BY e.disinfection_id
) approved WHERE d.disinfection_id = approved.disinfection_id;

ALTER TABLE driver_travel_plan DROP COLUMN route_to;
ALTER TABLE disinfection DROP COLUMN route_to;
CREATE INDEX idx_plan_destination ON driver_travel_plan(destination_facility_id);
CREATE INDEX idx_disinfection_destination ON disinfection(destination_facility_id);
