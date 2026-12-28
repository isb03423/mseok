-- 기본 당일 조회에서 모든 시연 운행의 출발·경유·도착을 함께 볼 수 있도록 시연 GPS를 갱신한다.
\set ON_ERROR_STOP on
\encoding UTF8
BEGIN;
SET LOCAL TIME ZONE 'Asia/Seoul';

DO $$
BEGIN
    IF current_database() <> 'mseok_demo' THEN
        RAISE EXCEPTION 'mseok_demo DB에서만 실행할 수 있습니다.';
    END IF;
END $$;
SELECT pg_advisory_xact_lock(284520261224);

CREATE TEMP TABLE daily_sites (
    region_no int PRIMARY KEY, origin_id bigint, checkpoint_id bigint, destination_id bigint,
    midpoint int, final_point int
) ON COMMIT DROP;
CREATE TEMP TABLE daily_points (
    region_no int, point_no int, elapsed_seconds numeric, latitude numeric(9,6), longitude numeric(9,6),
    speed_kmh numeric(6,2), PRIMARY KEY (region_no,point_no)
) ON COMMIT DROP;
\copy daily_sites FROM '/tmp/daily-route-sites.csv' CSV
\copy daily_points FROM '/tmp/daily-route-points.csv' CSV

CREATE TEMP TABLE daily_runs ON COMMIT DROP AS
WITH selected AS (
    SELECT p.plan_id, p.vehicle_id, p.started_at AS old_start, p.ended_at AS old_end,
        p.ended_at IS NULL AS running, p.departure_entry_id, p.arrival_entry_id,
        right(v.registration_no,4)::int AS vehicle_no, s.region_no, s.origin_id, s.checkpoint_id, s.destination_id,
        s.midpoint, s.final_point, origin.facility_name AS origin_name, destination.facility_name AS destination_name,
        destination.facility_subtype AS destination_type, origin.region AS origin_region,
        (SELECT min(u.user_id) FROM user_account u WHERE u.facility_id = origin.facility_id AND u.role = 'HUB_ADMIN') AS admin_id,
        (SELECT max(g.recorded_at) FROM gps_track g WHERE g.vehicle_id = p.vehicle_id AND g.source = 'DEVICE'
            AND g.recorded_at >= current_date) AS last_device_at
    FROM driver_travel_plan p JOIN vehicle v USING(vehicle_id)
    JOIN vehicle_entry e ON e.entry_id = p.departure_entry_id
    JOIN plate_recognition r USING(recognition_id)
    JOIN daily_sites s ON s.region_no = (right(v.registration_no,4)::int-1)%17+1
    JOIN facility origin ON origin.facility_id = s.origin_id AND origin.mafra_key IS NOT NULL
    JOIN facility destination ON destination.facility_id = s.destination_id
    WHERE v.registration_no BETWEEN 'DEMO-REG-0001' AND 'DEMO-REG-0129'
        AND r.event_key = 'demo-trip-' || (6000+right(v.registration_no,4)::int) || '-departure'
), endpoints AS (
    SELECT s.*, CASE WHEN running AND last_device_at IS NOT NULL THEN midpoint
                     WHEN running THEN (midpoint+final_point)/2 ELSE final_point END AS end_point
    FROM selected s
), timing AS (
    SELECT s.*, finish.elapsed_seconds AS travel_seconds, mid.elapsed_seconds AS checkpoint_seconds,
        greatest(current_date::timestamptz+interval '30 seconds',coalesce(last_device_at+interval '1 second',current_date::timestamptz)) AS earliest,
        date_trunc('second',now())-(20+vehicle_no%10*15)*interval '1 second' AS latest
    FROM endpoints s JOIN daily_points finish ON finish.region_no = s.region_no AND finish.point_no = s.end_point
    JOIN daily_points mid ON mid.region_no = s.region_no AND mid.point_no = s.midpoint
), starts AS (
    SELECT t.*, CASE WHEN running THEN latest-travel_seconds*interval '1 second'
                    ELSE earliest+(latest-earliest-travel_seconds*interval '1 second')*(vehicle_no*37%100)/100
                    END AS new_start
    FROM timing t
)
SELECT s.*, new_start+travel_seconds*interval '1 second' AS new_end,
       new_start+checkpoint_seconds*interval '1 second' AS new_checkpoint
FROM starts s;
CREATE UNIQUE INDEX ON daily_runs(vehicle_id);

DO $$
BEGIN
    IF (SELECT count(*) FROM daily_runs) <> 129 OR EXISTS (
        SELECT 1 FROM daily_runs WHERE new_start < earliest OR new_end >= now() OR new_end::date <> current_date
    ) THEN
        RAISE EXCEPTION '현재 날짜에 모든 도로 운행을 자연스러운 시간 간격으로 구성할 수 없습니다.';
    END IF;
END $$;

CREATE TEMP TABLE daily_events ON COMMIT DROP AS
SELECT t.*, e.entry_id, e.recognition_id, dt.code, dt.new_facility, dt.new_time,
       dt.new_time-e.attempted_at AS delta
FROM daily_runs t CROSS JOIN LATERAL (VALUES
    ('departure',t.origin_id,t.new_start), ('checkpoint',t.checkpoint_id,t.new_checkpoint),
    ('arrival',t.destination_id,CASE WHEN NOT t.running THEN t.new_end END)
) dt(code,new_facility,new_time)
JOIN plate_recognition recognition ON recognition.event_key = 'demo-trip-' || (6000+t.vehicle_no) || '-' || dt.code
JOIN vehicle_entry e ON e.recognition_id = recognition.recognition_id AND e.vehicle_id = t.vehicle_id
WHERE dt.new_time IS NOT NULL;
CREATE UNIQUE INDEX ON daily_events(entry_id);

DO $$
BEGIN
    IF (SELECT count(*) FROM daily_events) <> (SELECT sum(CASE WHEN running THEN 2 ELSE 3 END) FROM daily_runs) THEN
        RAISE EXCEPTION '기존 시설 이벤트를 확인하지 못했습니다.';
    END IF;
END $$;

CREATE TEMP TABLE daily_certs ON COMMIT DROP AS
SELECT d.disinfection_id, e.origin_id AS facility_id, e.origin_name, e.destination_id, e.origin_region,
       e.admin_id, e.delta, (d.certificate_at+e.delta)::date AS issue_date,
       d.facility_id AS previous_facility_id, d.certificate_at::date AS previous_issue_date
FROM disinfection d JOIN daily_events e USING(entry_id)
WHERE e.code = 'departure' AND d.completion_key LIKE 'demo-cert-%';

CREATE TEMP TABLE daily_cert_numbers ON COMMIT DROP AS
SELECT d.disinfection_id,d.facility_id,d.issue_date,coalesce(c.last_number,0)+row_number() OVER (
    PARTITION BY d.facility_id,d.issue_date ORDER BY d.disinfection_id) AS daily_no
FROM daily_certs d LEFT JOIN certificate_issue_counter c USING(facility_id,issue_date)
WHERE d.facility_id <> d.previous_facility_id OR d.issue_date <> d.previous_issue_date;

UPDATE disinfection d SET facility_id = t.facility_id, route_from = t.origin_name, destination_facility_id = t.destination_id,
    region_name = t.origin_region, confirmed_by = t.admin_id,
    started_at = d.started_at+t.delta, completed_at = d.completed_at+t.delta, valid_until = d.valid_until+t.delta,
    certificate_at = d.certificate_at+t.delta, created_at = d.created_at+t.delta,
    certificate_no = coalesce(n.facility_id::text || to_char(n.issue_date,'YYYYMMDD') || lpad(n.daily_no::text,6,'0'),d.certificate_no)
FROM daily_certs t LEFT JOIN daily_cert_numbers n USING(disinfection_id) WHERE d.disinfection_id = t.disinfection_id;

INSERT INTO certificate_issue_counter (facility_id,issue_date,last_number)
SELECT facility_id,issue_date,max(daily_no)::int FROM daily_cert_numbers GROUP BY 1,2
ON CONFLICT (facility_id,issue_date) DO UPDATE SET last_number = greatest(certificate_issue_counter.last_number,EXCLUDED.last_number);

UPDATE certificate_reprint r SET printed_at = least(r.printed_at+t.delta,now())
FROM daily_certs t WHERE r.disinfection_id = t.disinfection_id;

UPDATE plate_recognition r SET facility_id = e.new_facility,camera_code = 'DEMO-CAM-' || e.new_facility,
    recognized_at = r.recognized_at+e.delta,corrected_at = r.corrected_at+e.delta
FROM daily_events e WHERE r.recognition_id = e.recognition_id;

UPDATE vehicle_entry v SET facility_id = e.new_facility,attempted_at = e.new_time,judged_at = v.judged_at+e.delta,
    entry_result_at = v.entry_result_at+e.delta,reviewed_at = v.reviewed_at+e.delta,
    violation_detected_at = v.violation_detected_at+e.delta,manual_decided_at = v.manual_decided_at+e.delta
FROM daily_events e WHERE v.entry_id = e.entry_id;

-- 농가의 실제 진입 여부 및 소독필증 확인 상태에 따라 탐지 기록을 일치시킨다.
UPDATE vehicle_entry v SET violation_type = 'NO_RECORD',violation_detected_at = entry_result_at,
    review_status = CASE WHEN review_status = 'NONE' THEN 'PENDING' ELSE review_status END
FROM daily_events e WHERE v.entry_id = e.entry_id AND e.code = 'arrival' AND e.destination_type = 'FARM'
    AND v.judgment_reason = 'NO_RECORD' AND v.entry_result = 'ENTERED';

UPDATE vehicle_entry v SET violation_type = NULL,violation_detected_at = NULL
FROM daily_events e WHERE v.entry_id = e.entry_id AND e.code = 'arrival' AND e.destination_type <> 'FARM';
UPDATE violation_action a SET acted_at = a.acted_at+e.delta FROM daily_events e WHERE a.entry_id = e.entry_id;
UPDATE notification n SET facility_id = e.new_facility,created_at = n.created_at+e.delta,
    message = f.facility_name || ' 진입 차량의 방역 이력을 확인해 주세요.'
FROM daily_events e JOIN facility f ON f.facility_id = e.new_facility
WHERE n.target_type = 'VIOLATION' AND n.target_id = e.entry_id;

-- 장비로 수집한 실제 위치는 보존하고 합성 GPS만 새로 생성한다.
DELETE FROM gps_track g USING daily_runs t WHERE g.vehicle_id = t.vehicle_id AND g.source = 'MOCK'
    AND g.trip_scoped AND g.recorded_at >= t.old_start AND (t.old_end IS NULL OR g.recorded_at <= t.old_end);

UPDATE driver_travel_plan p SET route_from = t.origin_name,destination_facility_id = t.destination_id,started_at = t.new_start,
    ended_at = CASE WHEN NOT t.running THEN t.new_end END
FROM daily_runs t WHERE p.plan_id = t.plan_id;

INSERT INTO gps_track (vehicle_id,latitude,longitude,recorded_at,received_at,speed_kmh,source,trip_scoped)
SELECT t.vehicle_id,p.latitude,p.longitude,t.new_start+p.elapsed_seconds*interval '1 second',
       t.new_start+(p.elapsed_seconds+1)*interval '1 second',
       CASE WHEN p.point_no = 0 OR (NOT t.running AND p.point_no = t.end_point) THEN 0 ELSE p.speed_kmh END,'MOCK',true
FROM daily_runs t JOIN daily_points p ON p.region_no = t.region_no AND p.point_no <= t.end_point;

DO $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM daily_events e JOIN facility f ON f.facility_id = e.new_facility
        WHERE NOT EXISTS (SELECT 1 FROM gps_track g WHERE g.vehicle_id = e.vehicle_id AND g.recorded_at = e.new_time
            AND g.source = 'MOCK'
            AND 111200*sqrt(power(g.latitude-f.latitude,2)+power((g.longitude-f.longitude)*cos(radians(f.latitude)),2)) <= 250)
    ) OR EXISTS (SELECT 1 FROM daily_events WHERE new_time::date <> current_date) THEN
        RAISE EXCEPTION '당일 출발·경유·도착과 GPS 위치 연결을 확인하지 못했습니다.';
    END IF;
END $$;
COMMIT;
