-- 시연용 합성 시설의 참조 ID를 실제 공공시설에 연결하고 GPS 도로 형상을 갱신한다.
\set ON_ERROR_STOP on
\encoding UTF8
BEGIN;
SET LOCAL TIME ZONE 'Asia/Seoul';

DO $$
BEGIN
    IF current_database() <> 'mseok_demo' OR NOT EXISTS (SELECT 1 FROM vehicle WHERE registration_no = 'DEMO-REG-0001') THEN
        RAISE EXCEPTION '시연 전용 DB의 초기 데이터를 먼저 적재해야 합니다.';
    END IF;
END $$;
SELECT pg_advisory_xact_lock(284520261224);

CREATE TEMP TABLE public_route_sites (
    region_no int, site_no int, point_no int, seed_region text, mafra_key text, PRIMARY KEY (region_no,site_no)
) ON COMMIT DROP;
CREATE TEMP TABLE public_route_points (
    region_no int, point_no int, elapsed_seconds numeric, latitude numeric(9,6), longitude numeric(9,6),
    speed_kmh numeric(6,2), PRIMARY KEY (region_no,point_no)
) ON COMMIT DROP;
\copy public_route_sites FROM '/tmp/public-route-sites.csv' CSV
\copy public_route_points FROM '/tmp/public-route-points.csv' CSV

-- 기존 시설 ID를 그대로 사용하므로 차량 등록, 관리자 계정, 소독필증과 방문 이력의 FK가 유지된다.
CREATE TEMP TABLE facility_links ON COMMIT DROP AS
WITH named AS (
    SELECT s.*, seed_region || ' ' || (ARRAY['서부 거점소독시설','동부 거점소독시설','방역 통제초소',
        '축산농장','사료공장','축산자원센터'])[site_no] AS seed_name,
        CASE WHEN site_no <= 2 THEN 'DISINFECTION_HUB' WHEN site_no = 3 THEN 'CHECKPOINT'
             ELSE 'LIVESTOCK_FACILITY' END AS kind
    FROM public_route_sites s
)
SELECT n.*, coalesce(seed.facility_id, actual.facility_id) AS facility_id, actual.facility_id AS public_id,
       actual.facility_name AS public_name, actual.address AS public_address, actual.region AS public_region,
       actual.latitude AS public_latitude, actual.longitude AS public_longitude,
       actual.operating_hours, actual.public_contact_phone, actual.mafra_synced_at
FROM named n LEFT JOIN facility seed ON seed.facility_name = n.seed_name AND seed.facility_type = n.kind
LEFT JOIN facility actual ON actual.facility_type = n.kind AND actual.mafra_key = n.mafra_key;
CREATE UNIQUE INDEX ON facility_links(region_no,site_no);

DO $$
BEGIN
    IF (SELECT count(*) FROM facility_links WHERE facility_id IS NOT NULL) <> 102
        OR (SELECT count(*) FROM facility_links WHERE public_id IS NOT NULL) <> 51
        OR (SELECT count(DISTINCT public_id) FROM facility_links WHERE public_id IS NOT NULL) <> 51 THEN
        RAISE EXCEPTION '실제 시설 51곳과 시연 시설을 일대일로 연결하지 못했습니다.';
    END IF;
END $$;

-- 매칭에 사용한 중복 공공시설 신규 행은 연결을 이전하기 전에 제거한다.
-- 기존에 외래 키 참조가 생겼다면 PostgreSQL 제약으로 전체 트랜잭션을 취소한다.
DELETE FROM facility f USING facility_links l WHERE f.facility_id = l.public_id AND l.facility_id <> l.public_id;

UPDATE facility f SET facility_name = l.public_name, address = l.public_address, region = l.public_region,
    latitude = l.public_latitude, longitude = l.public_longitude, mafra_key = l.mafra_key,
    mafra_synced_at = l.mafra_synced_at, operating_hours = l.operating_hours,
    public_contact_phone = l.public_contact_phone, catalog_visible = TRUE,
    inspection_in_progress = FALSE, last_inspected_date = NULL, is_active = TRUE, updated_at = now()
FROM facility_links l WHERE f.facility_id = l.facility_id AND l.public_id <> l.facility_id;

UPDATE user_account u SET organization_name = l.public_name, updated_at = now()
FROM facility_links l WHERE u.facility_id = l.facility_id AND l.public_name IS NOT NULL AND u.role = 'HUB_ADMIN'
    AND u.organization_name IS DISTINCT FROM l.public_name;

-- 공공시설이 없는 시·도의 차량은 기존 합성 축산시설을 소속 시설로 사용한다.
UPDATE vehicle v SET home_facility_id = farm.facility_id FROM facility_links l JOIN facility_links farm
    ON farm.region_no = l.region_no AND farm.site_no = 4
WHERE v.home_facility_id = l.facility_id AND l.public_region IS NOT NULL
    AND split_part(l.public_region,' ',1) <> split_part(l.seed_region,' ',1)
    AND v.registration_no LIKE 'DEMO-REG-%';

UPDATE disinfection d SET route_from = l.public_name, region_name = l.public_region
FROM facility_links l WHERE d.facility_id = l.facility_id AND l.public_name IS NOT NULL
    AND d.completion_key LIKE 'demo-cert-%' AND d.route_from = l.seed_name;
UPDATE driver_travel_plan p SET route_from = l.public_name FROM facility_links l
WHERE l.public_name IS NOT NULL AND p.route_from = l.seed_name AND EXISTS (
    SELECT 1 FROM vehicle v WHERE v.vehicle_id = p.vehicle_id AND v.registration_no LIKE 'DEMO-REG-%');
UPDATE notification n SET message = replace(n.message,l.seed_name,l.public_name)
FROM facility_links l WHERE n.facility_id = l.facility_id AND l.public_name IS NOT NULL
    AND n.message LIKE '%' || l.seed_name || '%';

-- GPS 입력은 실제 시설 위치를 OSRM으로 연결한 새 형상을 사용한다.
-- 시작과 종료를 KST 당일 조회에서 확인할 수 있도록 마지막 수집 시각을 시연 시간에 맞춘다.
CREATE TEMP TABLE demo_road_trips ON COMMIT DROP AS
WITH routes AS (
    SELECT p.plan_id, p.vehicle_id, p.started_at AS old_started_at, p.ended_at AS old_ended_at,
        p.departure_entry_id, p.arrival_entry_id, right(v.registration_no,4)::int AS vehicle_no,
        origin.region_no, origin.point_no AS start_point, mid.point_no AS checkpoint_point,
        CASE WHEN p.ended_at IS NULL THEN (mid.point_no+destination.point_no)/2 ELSE destination.point_no END AS end_point,
        p.ended_at IS NULL AS open_trip,
        (SELECT max(g.recorded_at) FROM gps_track g WHERE g.vehicle_id = p.vehicle_id AND g.source = 'MOCK'
            AND g.recorded_at >= p.started_at AND (p.ended_at IS NULL OR g.recorded_at <= p.ended_at)) AS old_last_at
    FROM driver_travel_plan p JOIN vehicle v USING(vehicle_id)
    JOIN vehicle_entry dep ON dep.entry_id = p.departure_entry_id
    JOIN facility_links origin ON origin.facility_id = dep.facility_id AND origin.site_no <= 2
    JOIN facility_links mid ON mid.region_no = origin.region_no AND mid.site_no = 3
    JOIN facility_links destination ON destination.region_no = origin.region_no AND destination.facility_id = p.destination_facility_id
    JOIN plate_recognition recognition ON recognition.recognition_id = dep.recognition_id
    WHERE v.registration_no ~ '^DEMO-REG-[0-9]{4}$' AND right(v.registration_no,4)::int BETWEEN 1 AND 129
        AND recognition.event_key = 'demo-trip-' || (6000+right(v.registration_no,4)::int) || '-departure'
), timing AS (
    SELECT r.*, start.elapsed_seconds AS start_seconds, midpoint.elapsed_seconds AS checkpoint_seconds,
        finish.elapsed_seconds AS end_seconds,
        greatest(current_date::timestamptz+interval '2 seconds',
                 date_trunc('second',now())-(20+vehicle_no%12*25)*interval '1 second') AS new_last_at
    FROM routes r JOIN public_route_points start ON start.region_no = r.region_no AND start.point_no = r.start_point
    JOIN public_route_points midpoint ON midpoint.region_no = r.region_no AND midpoint.point_no = r.checkpoint_point
    JOIN public_route_points finish ON finish.region_no = r.region_no AND finish.point_no = r.end_point
)
SELECT t.*, new_last_at-(end_seconds-start_seconds)*interval '1 second' AS new_started_at,
       new_last_at-(end_seconds-checkpoint_seconds)*interval '1 second' AS new_checkpoint_at
FROM timing t;
CREATE UNIQUE INDEX ON demo_road_trips(vehicle_id);

CREATE TEMP TABLE route_event_shifts ON COMMIT DROP AS
SELECT e.entry_id, e.recognition_id, timing.event_code, timing.new_at-e.attempted_at AS delta
FROM demo_road_trips t CROSS JOIN LATERAL (VALUES
    ('departure',t.new_started_at), ('checkpoint',t.new_checkpoint_at),
    ('arrival',CASE WHEN NOT t.open_trip THEN t.new_last_at END)
) timing(event_code,new_at)
JOIN plate_recognition r ON r.event_key = 'demo-trip-' || (6000+t.vehicle_no) || '-' || timing.event_code
JOIN vehicle_entry e ON e.recognition_id = r.recognition_id AND e.vehicle_id = t.vehicle_id
WHERE timing.new_at IS NOT NULL;
CREATE UNIQUE INDEX ON route_event_shifts(entry_id);

DO $$
BEGIN
    IF (SELECT count(*) FROM demo_road_trips) <> 129 OR (SELECT count(*) FROM route_event_shifts) <> 379
        OR EXISTS (SELECT 1 FROM demo_road_trips WHERE old_last_at IS NULL) THEN
        RAISE EXCEPTION '기존 GPS 운행 및 시설 출입 이력을 모두 연결하지 못했습니다.';
    END IF;
END $$;

-- 필증의 발급일이 변경된 경우 현재 발급 카운터를 사용하여 새로운 번호를 배정한다.
CREATE TEMP TABLE route_cert_times ON COMMIT DROP AS
SELECT d.disinfection_id, d.facility_id, e.delta, (d.certificate_at+e.delta)::date AS issue_date,
       d.certificate_at::date AS original_issue_date
FROM disinfection d JOIN route_event_shifts e USING(entry_id)
WHERE e.event_code = 'departure' AND d.completion_key LIKE 'demo-cert-%';

CREATE TEMP TABLE route_cert_numbers ON COMMIT DROP AS
SELECT t.disinfection_id, t.facility_id, t.issue_date, coalesce(c.last_number,0)+row_number() OVER (
    PARTITION BY t.facility_id,t.issue_date ORDER BY t.disinfection_id) AS daily_no
FROM route_cert_times t LEFT JOIN certificate_issue_counter c USING(facility_id,issue_date)
WHERE t.issue_date <> t.original_issue_date;

UPDATE disinfection d SET started_at = d.started_at+t.delta, completed_at = d.completed_at+t.delta,
    valid_until = d.valid_until+t.delta, certificate_at = d.certificate_at+t.delta, created_at = d.created_at+t.delta,
    certificate_no = coalesce(n.facility_id::text || to_char(n.issue_date,'YYYYMMDD') || lpad(n.daily_no::text,6,'0'),d.certificate_no)
FROM route_cert_times t LEFT JOIN route_cert_numbers n USING(disinfection_id) WHERE d.disinfection_id = t.disinfection_id;

INSERT INTO certificate_issue_counter(facility_id,issue_date,last_number)
SELECT facility_id,issue_date,max(daily_no)::int FROM route_cert_numbers GROUP BY 1,2
ON CONFLICT (facility_id,issue_date) DO UPDATE SET last_number = greatest(certificate_issue_counter.last_number,EXCLUDED.last_number);

UPDATE certificate_reprint r SET printed_at = r.printed_at+t.delta FROM route_cert_times t
WHERE r.disinfection_id = t.disinfection_id;
UPDATE plate_recognition r SET recognized_at = r.recognized_at+s.delta, corrected_at = r.corrected_at+s.delta
FROM route_event_shifts s WHERE r.recognition_id = s.recognition_id;
UPDATE vehicle_entry e SET attempted_at = e.attempted_at+s.delta, judged_at = e.judged_at+s.delta,
    entry_result_at = e.entry_result_at+s.delta, reviewed_at = e.reviewed_at+s.delta,
    violation_detected_at = e.violation_detected_at+s.delta, manual_decided_at = e.manual_decided_at+s.delta
FROM route_event_shifts s WHERE e.entry_id = s.entry_id;
UPDATE violation_action a SET acted_at = a.acted_at+s.delta FROM route_event_shifts s WHERE a.entry_id = s.entry_id;
UPDATE notification n SET created_at = n.created_at+s.delta FROM route_event_shifts s
WHERE n.target_type = 'VIOLATION' AND n.target_id = s.entry_id;

DELETE FROM gps_track g USING demo_road_trips t WHERE g.vehicle_id = t.vehicle_id AND g.source = 'MOCK'
    AND g.trip_scoped AND g.recorded_at BETWEEN t.old_started_at AND t.old_last_at;
UPDATE driver_travel_plan p SET started_at = t.new_started_at, ended_at = CASE WHEN NOT t.open_trip THEN t.new_last_at END
FROM demo_road_trips t WHERE p.plan_id = t.plan_id;
INSERT INTO gps_track (vehicle_id, latitude, longitude, recorded_at, received_at, speed_kmh, source, trip_scoped)
SELECT t.vehicle_id,p.latitude,p.longitude,t.new_started_at+(p.elapsed_seconds-t.start_seconds)*interval '1 second',
       t.new_started_at+(p.elapsed_seconds-t.start_seconds+1)*interval '1 second',
       CASE WHEN p.point_no = t.start_point OR (NOT t.open_trip AND p.point_no = t.end_point) THEN 0 ELSE p.speed_kmh END,
       'MOCK',true
FROM demo_road_trips t JOIN public_route_points p ON p.region_no = t.region_no AND p.point_no BETWEEN t.start_point AND t.end_point;

-- 공공시설 좌표와 OSRM 도로 스냅 좌표가 허용 범위에 있고 각 출입 이벤트에 GPS 기록이 있는지 확인한다.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM facility f WHERE f.facility_type IN ('DISINFECTION_HUB','CHECKPOINT')
        AND f.mafra_key IS NULL AND f.address LIKE '% (시연용 시설)') THEN
        RAISE EXCEPTION '공공시설에 연결되지 않은 시연 시설이 남았습니다.';
    END IF;
    IF EXISTS (
        SELECT 1 FROM route_event_shifts s JOIN vehicle_entry e USING(entry_id) JOIN facility f USING(facility_id)
        WHERE NOT EXISTS (SELECT 1 FROM gps_track g WHERE g.vehicle_id = e.vehicle_id AND g.recorded_at = e.attempted_at
            AND 111200*sqrt(power(g.latitude-f.latitude,2)+power((g.longitude-f.longitude)*cos(radians(f.latitude)),2)) < 1500)
    ) THEN
        RAISE EXCEPTION '실제 시설 진입로와 GPS 경로의 연결을 확인하지 못했습니다.';
    END IF;
END $$;
COMMIT;
