-- 독립 Docker 시연 DB 전용. 도로 좌표와 실측 GPS 구간은 로컬 CSV로 입력한다.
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
SELECT EXISTS (SELECT 1 FROM user_account WHERE login_id = 'seed.control') AS seeded \gset
\if :seeded
    -- 날짜가 바뀐 시연에서는 첨부 GPS 차량의 측정 간격을 유지하며 오늘로 옮긴다.
    CREATE TEMP TABLE demo_actual_shift ON COMMIT DROP AS
    SELECT p.plan_id, p.vehicle_id, p.started_at, p.ended_at,
           greatest(current_date::timestamptz, least((current_date+TIME '07:31')::timestamptz,
                now()-(p.ended_at-p.started_at)-interval '30 seconds'))-p.started_at AS time_shift
    FROM driver_travel_plan p JOIN vehicle v USING(vehicle_id)
    WHERE v.registration_no = 'DEMO-REG-4000' AND p.route_from = 'GPS 측정 시작 지점'
        AND p.destination_facility_id IS NULL AND p.ended_at IS NOT NULL AND p.started_at::date <> current_date;

    UPDATE gps_track g SET recorded_at = g.recorded_at+s.time_shift, received_at = g.received_at+s.time_shift
    FROM demo_actual_shift s WHERE g.vehicle_id = s.vehicle_id AND g.source = 'MOCK'
        AND g.recorded_at BETWEEN s.started_at AND s.ended_at;
    UPDATE driver_travel_plan p SET started_at = p.started_at+s.time_shift, ended_at = p.ended_at+s.time_shift
    FROM demo_actual_shift s WHERE p.plan_id = s.plan_id;
    \echo 'BIONEX demo seed already loaded; GPS demo date checked.'
    COMMIT;
    \quit
\endif
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM vehicle) OR EXISTS (SELECT 1 FROM user_account) OR EXISTS (SELECT 1 FROM facility) THEN
        RAISE EXCEPTION '시연 데이터는 빈 전용 DB에만 처음 적재할 수 있습니다.';
    END IF;
END $$;

\set seed_password_hash ''
\getenv seed_password_hash BIONEX_SEED_PASSWORD_HASH
CREATE TEMP TABLE demo_context ON COMMIT DROP AS
SELECT date_trunc('second', now()) AS as_of, :'seed_password_hash' AS password_hash;
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM demo_context WHERE password_hash ~ '^[$]2[aby][$][0-9]{2}[$][./A-Za-z0-9]{53}$') THEN
        RAISE EXCEPTION '시연 관리자 BCrypt 비밀번호 해시가 필요합니다.';
    END IF;
END $$;

CREATE TEMP TABLE demo_sites (
    region_no int, site_no int, point_no int, region text, latitude numeric(9,6), longitude numeric(9,6),
    PRIMARY KEY (region_no, site_no)
) ON COMMIT DROP;
CREATE TEMP TABLE demo_points (
    region_no int, point_no int, elapsed_seconds numeric, latitude numeric(9,6), longitude numeric(9,6),
    speed_kmh numeric(6,2), PRIMARY KEY (region_no, point_no)
) ON COMMIT DROP;
\copy demo_sites FROM '/tmp/demo-sites.csv' CSV
\copy demo_points FROM '/tmp/demo-points.csv' CSV

-- 전국 17개 시·도에 각각 두 거점, 한 초소, 세 축산시설을 배치한다.
CREATE TEMP TABLE demo_facility_specs ON COMMIT DROP AS
SELECT s.*,
       CASE WHEN site_no <= 2 THEN 'DISINFECTION_HUB' WHEN site_no = 3 THEN 'CHECKPOINT'
            ELSE 'LIVESTOCK_FACILITY' END AS facility_type,
       CASE WHEN site_no = 4 THEN 'FARM' WHEN site_no = 5 THEN 'FEED_MILL'
            WHEN site_no = 6 THEN (ARRAY['FARM','SLAUGHTERHOUSE','MANURE_PLANT'])[region_no%3+1] END AS subtype,
       region || ' ' || (ARRAY['서부 거점소독시설','동부 거점소독시설','방역 통제초소',
                              '축산농장','사료공장','축산자원센터'])[site_no] AS facility_name
FROM demo_sites s;

INSERT INTO facility (facility_type, facility_subtype, facility_name, address, latitude, longitude, region,
                      is_active, is_high_risk, inspection_in_progress, last_inspected_date)
SELECT facility_type, subtype, facility_name, region || ' (시연용 시설)', latitude, longitude, region,
       NOT (site_no = 6 AND region_no%5 = 0), site_no = 6 AND subtype IN ('SLAUGHTERHOUSE','MANURE_PLANT'),
       site_no = 2 AND region_no%4 = 0, current_date - (region_no*7+site_no*3)%45
FROM demo_facility_specs ORDER BY region_no, site_no;

CREATE TEMP TABLE demo_facilities ON COMMIT DROP AS
SELECT s.region_no, s.site_no, s.point_no, f.*
FROM demo_facility_specs s JOIN facility f USING (facility_name);
CREATE UNIQUE INDEX ON demo_facilities (region_no, site_no);

INSERT INTO user_account (login_id, password_hash, user_name, role, organization_name, phone, created_at)
SELECT 'seed.control', c.password_hash, '통합관리자', 'CONTROL_ADMIN', 'BIONEX 시연', '01000009001',
       c.as_of - interval '900 days' FROM demo_context c;

INSERT INTO user_account (login_id, password_hash, user_name, role, facility_id, organization_name, phone, created_at)
SELECT 'seed.hub' || lpad(((f.region_no-1)*2+f.site_no)::text,2,'0'), c.password_hash,
       '거점관리자 ' || (f.region_no*2+f.site_no-2), 'HUB_ADMIN', f.facility_id, f.facility_name,
       '010000091' || lpad(((f.region_no-1)*2+f.site_no)::text,2,'0'), c.as_of - interval '900 days'
FROM demo_facilities f CROSS JOIN demo_context c WHERE f.site_no <= 2;

-- 합성 이름과 전화번호를 사용한다. 첫 운전자는 모의 본인인증으로 실제 화면에 진입할 수 있다.
INSERT INTO user_account (user_name, role, organization_name, phone, created_at)
SELECT CASE WHEN n = 1 THEN '테스트운전자' ELSE
           (ARRAY['김','이','박','최','정','강','조','윤','장','임','한','오','서','신','권','황','안','송'])[n%18+1]
           || (ARRAY['민','현','지','성','영','재','훈','수','동','상','종','진','유','원','태','은','준','경'])[(n/18)%18+1]
           || (ARRAY['수','호','철','우','민','진','석','영','훈','현','준','일','빈','준','서','환','경','욱'])[(n/324)%18+1]
       END, 'DRIVER', 'BIONEX 시연', '0100000' || lpad((n-1)::text,4,'0'), c.as_of - interval '950 days'
FROM generate_series(1,2800) n CROSS JOIN demo_context c;

CREATE TEMP TABLE demo_drivers ON COMMIT DROP AS
SELECT right(phone,4)::int+1 AS driver_no, user_id, user_name, phone
FROM user_account WHERE role = 'DRIVER';
CREATE UNIQUE INDEX ON demo_drivers(driver_no);

CREATE TEMP TABLE demo_hubs ON COMMIT DROP AS
SELECT f.region_no, f.site_no, u.user_id FROM demo_facilities f JOIN user_account u USING(facility_id)
WHERE u.role = 'HUB_ADMIN';

-- 제공된 19개 차량 유형 통계의 비율을 최대 나머지 방식으로 4,000대에 맞춘다.
CREATE TEMP TABLE demo_vehicle_types ON COMMIT DROP AS
WITH weights(code, weight) AS (VALUES
    ('VT01',21785), ('VT02',656), ('VT03',2690), ('VT04',911), ('VT05',11911),
    ('VT06',569), ('VT07',2219), ('VT08',1368), ('VT09',1676), ('VT10',48),
    ('VT11',77), ('VT12',74), ('VT13',1222), ('VT14',1031), ('VT15',3641),
    ('VT16',2803), ('VT17',372), ('VT18',173), ('VT19',9084)
), quotas AS (
    SELECT code, 4000.0 * weight / sum(weight) OVER () AS quota FROM weights
), allocations AS (
    SELECT code, floor(quota)::int AS base, row_number() OVER (ORDER BY quota-floor(quota) DESC, code) AS remainder_rank,
           4000-sum(floor(quota)) OVER () AS remaining FROM quotas
), distributed AS (
    SELECT code, row_number() OVER (ORDER BY code, n) AS position
    FROM allocations CROSS JOIN LATERAL generate_series(1, base+(remainder_rank<=remaining)::int) n
), shuffled AS (
    SELECT n AS vehicle_no, row_number() OVER (ORDER BY md5('demo-vehicle-' || n)) AS position
    FROM generate_series(1,4000) n
)
SELECT vehicle_no, code FROM shuffled JOIN distributed USING(position);

INSERT INTO vehicle (owner_user_id, plate_no, vehicle_type, registration_no, home_facility_id, status,
                     registered_at, created_at, updated_at, memo)
SELECT d.user_id,
       CASE WHEN t.vehicle_no = 4000 THEN '99하9999' ELSE
           (80+t.vehicle_no*7%18)::text || (ARRAY['가','나','다','라','마','바','사','아','자','하'])[t.vehicle_no%10+1]
           || lpad(t.vehicle_no::text,4,'0') END,
       t.code, 'DEMO-REG-' || lpad(t.vehicle_no::text,4,'0'), f.facility_id,
       CASE WHEN t.vehicle_no <= 129 OR t.vehicle_no = 4000 THEN 'ACTIVE'
            WHEN t.vehicle_no%67 = 0 THEN 'CANCELLED' WHEN t.vehicle_no%43 = 0 THEN 'SUSPENDED'
            ELSE 'ACTIVE' END,
       c.as_of - (CASE WHEN t.vehicle_no = 4000 THEN 900 ELSE 130+t.vehicle_no*7%500 END) * interval '1 day',
       c.as_of - (CASE WHEN t.vehicle_no = 4000 THEN 900 ELSE 130+t.vehicle_no*7%500 END) * interval '1 day',
       c.as_of - interval '1 day', '시연용 합성 등록 차량'
FROM demo_vehicle_types t
JOIN demo_drivers d ON d.driver_no = (t.vehicle_no-1)%2800+1
JOIN demo_facilities f ON f.region_no = CASE WHEN t.vehicle_no = 4000 THEN 4 ELSE (t.vehicle_no-1)%17+1 END
    AND f.site_no = 1+t.vehicle_no%2
CROSS JOIN demo_context c ORDER BY t.vehicle_no;

CREATE TEMP TABLE demo_vehicles ON COMMIT DROP AS
SELECT t.vehicle_no, v.*, f.region_no, f.region, d.user_name, d.phone
FROM demo_vehicle_types t JOIN vehicle v ON v.registration_no = 'DEMO-REG-' || lpad(t.vehicle_no::text,4,'0')
JOIN demo_facilities f ON v.home_facility_id = f.facility_id
JOIN demo_drivers d ON d.user_id = v.owner_user_id;
CREATE UNIQUE INDEX ON demo_vehicles(vehicle_no);

INSERT INTO driver_vehicle_registration (vehicle_id, applicant_id, ownership_type, company_name, privacy_consent, consented_at)
SELECT v.vehicle_id, v.owner_user_id, CASE WHEN vehicle_no%3 = 0 THEN 'COMPANY_OR_OTHER' ELSE 'SELF' END,
       CASE WHEN vehicle_no%3 = 0 THEN split_part(v.region,' ',1) || '축산운송' END, true, v.registered_at
FROM demo_vehicles v;

-- GPS가 없는 과거 운행은 해당 권역 내 소독시설에서 축산시설로 이동한 이력으로 구성한다.
CREATE TEMP TABLE demo_journeys ON COMMIT DROP AS
WITH active AS (
    SELECT v.*, row_number() OVER (ORDER BY vehicle_no) AS position, count(*) OVER () AS total
    FROM demo_vehicles v WHERE status = 'ACTIVE' AND vehicle_no BETWEEN 130 AND 3999
), past_trips AS (
    SELECT n AS journey_no, v.vehicle_no, v.region_no, 1+n%2 AS origin_site, 4+n%3 AS destination_site,
           CASE WHEN n <= 100 THEN c.as_of-(20+n*21)*interval '1 second'
                ELSE current_date-(1+(n*13)%27+((n-1)/v.total)*30)*interval '1 day'
                     +(6+n*17%14)*interval '1 hour'+(n*31%60)*interval '1 minute' END AS arrived_at,
           (22+n*19%80)*interval '1 minute' AS travel_time
    FROM generate_series(1,6000) n JOIN active v ON v.position = (n-1)%v.total+1
    CROSS JOIN demo_context c
), road_trips AS (
    SELECT 6000+v.vehicle_no AS journey_no, v.vehicle_no, v.region_no, origin.site_no AS origin_site,
           destination.site_no AS destination_site, origin.point_no AS first_point, destination.point_no AS last_point,
           CASE WHEN v.vehicle_no <= 8 THEN (checkpoint.point_no+destination.point_no)/2 ELSE destination.point_no END
               AS final_point,
           v.vehicle_no <= 8 AS open_trip,
           c.as_of-CASE WHEN v.vehicle_no <= 30 THEN (20+v.vehicle_no%12*25)*interval '1 second'
                        ELSE (1+v.vehicle_no%12)*interval '1 day'+(v.vehicle_no*31%720)*interval '1 minute' END AS arrived_at
    FROM demo_vehicles v JOIN demo_facilities origin ON origin.region_no = v.region_no AND origin.site_no = 1+v.vehicle_no%2
    JOIN demo_facilities checkpoint ON checkpoint.region_no = v.region_no AND checkpoint.site_no = 3
    JOIN demo_facilities destination ON destination.region_no = v.region_no AND destination.site_no = 4+v.vehicle_no%3
    CROSS JOIN demo_context c WHERE v.vehicle_no BETWEEN 1 AND 129
), combined AS (
    SELECT journey_no, vehicle_no, region_no, origin_site, destination_site, false AS road_trip, false AS open_trip,
           NULL::int AS first_point, NULL::int AS final_point, arrived_at-travel_time AS departed_at,
           NULL::timestamptz AS checkpoint_at, arrived_at
    FROM past_trips
    UNION ALL
    SELECT r.journey_no, r.vehicle_no, r.region_no, r.origin_site, r.destination_site, true, r.open_trip,
           r.first_point, r.final_point, r.arrived_at-(finish.elapsed_seconds-start.elapsed_seconds)*interval '1 second',
           r.arrived_at-(finish.elapsed_seconds-midpoint.elapsed_seconds)*interval '1 second', r.arrived_at
    FROM road_trips r JOIN demo_points start ON start.region_no = r.region_no AND start.point_no = r.first_point
    JOIN demo_points finish ON finish.region_no = r.region_no AND finish.point_no = r.final_point
    JOIN demo_facilities midsite ON midsite.region_no = r.region_no AND midsite.site_no = 3
    JOIN demo_points midpoint ON midpoint.region_no = r.region_no AND midpoint.point_no = midsite.point_no
)
SELECT c.*, v.vehicle_id, v.owner_user_id, v.plate_no, v.vehicle_type, v.user_name, v.phone,
       origin.facility_id AS origin_id, origin.facility_name AS origin_name,
       checkpoint.facility_id AS checkpoint_id, destination.facility_id AS destination_id,
       destination.facility_name AS destination_name, destination.facility_subtype AS destination_subtype,
       h.user_id AS hub_admin_id, v.region,
       CASE WHEN v.vehicle_no%31 = 0 THEN 'MISSING' WHEN (v.vehicle_no/17+v.vehicle_no%17*7)%17 = 0 THEN 'EXPIRED'
            ELSE 'VALID' END AS cert_state,
       CASE WHEN journey_no%4 = 0 THEN '정기운행' ELSE '시설방문' END AS route_type
FROM combined c JOIN demo_vehicles v USING (vehicle_no, region_no)
JOIN demo_facilities origin ON origin.region_no = c.region_no AND origin.site_no = c.origin_site
JOIN demo_facilities destination ON destination.region_no = c.region_no AND destination.site_no = c.destination_site
JOIN demo_facilities checkpoint ON checkpoint.region_no = c.region_no AND checkpoint.site_no = 3
JOIN demo_hubs h ON h.region_no = c.region_no AND h.site_no = c.origin_site;
CREATE UNIQUE INDEX ON demo_journeys(journey_no);

-- 발급번호는 운영 발급 규칙과 같은 시설 ID + KST 발급일 + 일련번호를 사용한다.
CREATE TEMP TABLE demo_certs ON COMMIT DROP AS
WITH timing AS (
    SELECT j.*, departed_at-CASE WHEN cert_state = 'EXPIRED' THEN interval '30 hours'
                                 ELSE interval '5 minutes' END AS completed_at
    FROM demo_journeys j WHERE cert_state <> 'MISSING'
)
SELECT t.*, (completed_at+interval '30 seconds')::date AS issue_date,
       row_number() OVER (PARTITION BY origin_id, (completed_at+interval '30 seconds')::date
                          ORDER BY completed_at, journey_no) AS daily_no
FROM timing t;

INSERT INTO disinfection (vehicle_id, plate_no, facility_id, started_at, completed_at, valid_until,
                          disinfection_note, certificate_no, certificate_at, driver_name, driver_phone,
                          route_from, destination_facility_id, confirmed_by, created_at, vehicle_type,
                          disinfection_zone_type, region_name, completion_key)
SELECT vehicle_id, plate_no, origin_id, completed_at-interval '4 minutes', completed_at,
       completed_at+p.disinfect_valid_hours*interval '1 hour', '차량 외부 및 바퀴 소독 완료',
       origin_id::text || to_char(issue_date,'YYYYMMDD') || lpad(daily_no::text,6,'0'),
       completed_at+interval '30 seconds', user_name, phone, origin_name, destination_id, hub_admin_id, completed_at,
       vehicle_type, CASE WHEN journey_no%12 = 0 THEN '위험지역' ELSE '관리지역' END, region,
       'demo-cert-' || journey_no
FROM demo_certs CROSS JOIN judgment_policy p WHERE p.effective_to IS NULL;

INSERT INTO certificate_issue_counter (facility_id, issue_date, last_number)
SELECT origin_id, issue_date, max(daily_no)::int FROM demo_certs GROUP BY origin_id, issue_date;

-- GPS 운행은 실제 도로의 시작·초소·도착 지점과 시설 출입 시각을 함께 사용한다.
CREATE TEMP TABLE demo_events ON COMMIT DROP AS
SELECT j.*, e.event_code, e.facility_id, e.occurred_at, e.direction,
       CASE WHEN e.event_code = 'arrival' AND cert_state = 'MISSING' AND journey_no%4 = 0 THEN 'NOT_ENTERED'
            ELSE 'ENTERED' END AS entry_result,
       e.event_code = 'arrival' AND destination_subtype = 'FARM' AND cert_state = 'MISSING'
           AND journey_no%4 <> 0 AS detected
FROM demo_journeys j CROSS JOIN LATERAL (VALUES
    ('departure',origin_id,departed_at,'OUT'), ('checkpoint',checkpoint_id,checkpoint_at,'PASS'),
    ('arrival',destination_id,CASE WHEN NOT open_trip THEN arrived_at END,'IN')
) e(event_code,facility_id,occurred_at,direction) WHERE e.occurred_at IS NOT NULL;

INSERT INTO plate_recognition (facility_id, camera_code, recognized_at, recognized_plate, detection_confidence,
                               ocr_confidence, result, event_key)
SELECT facility_id, 'DEMO-CAM-' || facility_id, occurred_at, plate_no,
       0.88+(journey_no%12)*0.01, 0.90+(journey_no%10)*0.01, 'SUCCESS', 'demo-trip-' || journey_no || '-' || event_code
FROM demo_events;

INSERT INTO vehicle_entry (recognition_id, facility_id, vehicle_id, plate_no, attempted_at, entry_direction,
                           judgment, judgment_reason, disinfection_id, judged_at, policy_id, gate_command,
                           entry_result, entry_result_at, reported_gate_command, review_status,
                           reviewed_by, reviewed_at, review_result, review_note, route_type,
                           violation_type, violation_detected_at)
SELECT r.recognition_id, e.facility_id, e.vehicle_id, e.plate_no, e.occurred_at, e.direction,
       CASE WHEN e.cert_state = 'VALID' THEN 'FULFILLED' ELSE 'UNFULFILLED' END,
       CASE e.cert_state WHEN 'VALID' THEN 'DISINFECT_OK' WHEN 'EXPIRED' THEN 'EXPIRED' ELSE 'NO_RECORD' END,
       d.disinfection_id, e.occurred_at+interval '1 second', p.policy_id,
       CASE WHEN e.entry_result = 'NOT_ENTERED' THEN 'HOLD' ELSE 'OPEN' END, e.entry_result,
       e.occurred_at+interval '3 seconds', CASE WHEN e.entry_result = 'NOT_ENTERED' THEN 'HOLD' ELSE 'OPEN' END,
       CASE WHEN NOT e.detected THEN 'NONE' WHEN e.journey_no%3 = 0 THEN 'DONE'
            WHEN e.journey_no%3 = 1 THEN 'IN_PROGRESS' ELSE 'PENDING' END,
       CASE WHEN e.detected AND e.journey_no%3 <> 2 THEN control.user_id END,
       CASE WHEN e.detected AND e.journey_no%3 <> 2 THEN e.occurred_at+interval '8 seconds' END,
       CASE WHEN e.detected AND e.journey_no%3 = 0 THEN 'VIOLATION' END,
       CASE WHEN e.detected AND e.journey_no%3 = 0 THEN '농장 진입 및 방역 기록 확인' END,
       e.route_type, CASE WHEN e.detected THEN 'NO_RECORD' END,
       CASE WHEN e.detected THEN e.occurred_at+interval '3 seconds' END
FROM demo_events e JOIN plate_recognition r ON r.facility_id = e.facility_id
    AND r.event_key = 'demo-trip-' || e.journey_no || '-' || e.event_code
LEFT JOIN disinfection d ON d.completion_key = 'demo-cert-' || e.journey_no
CROSS JOIN judgment_policy p CROSS JOIN user_account control
WHERE p.effective_to IS NULL AND control.login_id = 'seed.control';

CREATE TEMP TABLE demo_entry_ids ON COMMIT DROP AS
SELECT e.*, v.entry_id FROM demo_events e JOIN plate_recognition r ON r.facility_id = e.facility_id
    AND r.event_key = 'demo-trip-' || e.journey_no || '-' || e.event_code
JOIN vehicle_entry v USING (recognition_id);
CREATE UNIQUE INDEX ON demo_entry_ids(journey_no,event_code);

UPDATE disinfection d SET entry_id = e.entry_id FROM demo_entry_ids e
WHERE e.event_code = 'departure' AND e.cert_state = 'VALID' AND d.completion_key = 'demo-cert-' || e.journey_no;

INSERT INTO driver_travel_plan (vehicle_id, driver_id, route_from, destination_facility_id, started_at, ended_at,
                                departure_entry_id, arrival_entry_id, auto_started)
SELECT j.vehicle_id, j.owner_user_id, j.origin_name, j.destination_id, j.departed_at,
       CASE WHEN NOT j.open_trip THEN j.arrived_at END, dep.entry_id, arr.entry_id, j.open_trip
FROM demo_journeys j JOIN demo_entry_ids dep ON dep.journey_no = j.journey_no AND dep.event_code = 'departure'
LEFT JOIN demo_entry_ids arr ON arr.journey_no = j.journey_no AND arr.event_code = 'arrival';

INSERT INTO gps_track (vehicle_id, latitude, longitude, recorded_at, received_at, speed_kmh, source, trip_scoped)
SELECT j.vehicle_id, p.latitude, p.longitude, j.departed_at+(p.elapsed_seconds-start.elapsed_seconds)*interval '1 second',
       j.departed_at+(p.elapsed_seconds-start.elapsed_seconds+1)*interval '1 second',
       CASE WHEN p.point_no = j.first_point OR (NOT j.open_trip AND p.point_no = j.final_point) THEN 0 ELSE p.speed_kmh END,
       'MOCK', true
FROM demo_journeys j JOIN demo_points start ON start.region_no = j.region_no AND start.point_no = j.first_point
JOIN demo_points p ON p.region_no = j.region_no AND p.point_no BETWEEN j.first_point AND j.final_point
WHERE j.road_trip;

-- 첨부 GPS는 실측 좌표와 간격을 유지하고 날짜를 시연일로 이동한다.
-- 원본 장소를 시설로 간주하지 않고 별도의 합성 차량 운행으로만 제공한다.
CREATE TEMP TABLE demo_actual_trip ON COMMIT DROP AS
WITH duration AS (SELECT max(elapsed_seconds)*interval '1 second' AS travel_time FROM demo_points WHERE region_no = 0)
SELECT v.vehicle_id, v.owner_user_id, duration.travel_time,
       greatest(current_date::timestamptz,
                least((current_date+TIME '07:31')::timestamptz, c.as_of-duration.travel_time-interval '30 seconds'))
           AS departed_at
FROM demo_vehicles v CROSS JOIN duration CROSS JOIN demo_context c WHERE vehicle_no = 4000;

INSERT INTO driver_travel_plan (vehicle_id, driver_id, route_from, destination_facility_id, started_at, ended_at)
SELECT vehicle_id, owner_user_id, 'GPS 측정 시작 지점', NULL, departed_at, departed_at+travel_time
FROM demo_actual_trip;

INSERT INTO gps_track (vehicle_id, latitude, longitude, recorded_at, received_at, speed_kmh, source, trip_scoped)
SELECT t.vehicle_id, p.latitude, p.longitude, t.departed_at+p.elapsed_seconds*interval '1 second',
       t.departed_at+(p.elapsed_seconds+1)*interval '1 second', p.speed_kmh, 'MOCK', true
FROM demo_actual_trip t CROSS JOIN demo_points p WHERE p.region_no = 0;

-- 미등록 차량과 번호판 인식 실패 사례도 소량 포함한다.
CREATE TEMP TABLE demo_exceptions ON COMMIT DROP AS
SELECT n AS seq, f.facility_id, c.as_of-(60+n*73)*interval '1 minute' AS occurred_at,
       CASE WHEN n <= 42 THEN '98하' || (6000+n)::text END AS plate_no
FROM generate_series(1,64) n JOIN demo_facilities f ON f.region_no = (n-1)%17+1 AND f.site_no = 4
CROSS JOIN demo_context c;

INSERT INTO plate_recognition (facility_id, camera_code, recognized_at, recognized_plate, detection_confidence,
                               ocr_confidence, result, event_key)
SELECT facility_id, 'DEMO-CAM-' || facility_id, occurred_at, plate_no,
       CASE WHEN plate_no IS NULL THEN 0.42 ELSE 0.96 END,
       CASE WHEN plate_no IS NULL THEN 0.39 ELSE 0.95 END,
       CASE WHEN plate_no IS NOT NULL THEN 'SUCCESS' WHEN seq%2 = 0 THEN 'FAIL' ELSE 'LOW_CONFIDENCE' END,
       'demo-exception-' || seq FROM demo_exceptions;

INSERT INTO vehicle_entry (recognition_id, facility_id, plate_no, attempted_at, entry_direction,
                           judgment, judgment_reason, judged_at, policy_id, gate_command, entry_result,
                           entry_result_at, reported_gate_command, review_status, route_type,
                           violation_type, violation_detected_at)
SELECT r.recognition_id, e.facility_id, e.plate_no, e.occurred_at, 'IN', 'NEEDS_CHECK',
       CASE WHEN e.plate_no IS NULL THEN 'RECOGNITION_FAIL' ELSE 'UNREGISTERED' END,
       e.occurred_at+interval '1 second', p.policy_id, 'HOLD',
       CASE WHEN e.plate_no IS NOT NULL AND e.seq%3 = 0 THEN 'ENTERED' ELSE 'NOT_ENTERED' END,
       e.occurred_at+interval '3 seconds', CASE WHEN e.plate_no IS NOT NULL AND e.seq%3 = 0 THEN 'OPEN' ELSE 'HOLD' END,
       CASE WHEN e.plate_no IS NOT NULL AND e.seq%3 = 0 THEN 'PENDING' ELSE 'NONE' END, '시설방문',
       CASE WHEN e.plate_no IS NOT NULL AND e.seq%3 = 0 THEN 'UNREGISTERED' END,
       CASE WHEN e.plate_no IS NOT NULL AND e.seq%3 = 0 THEN e.occurred_at+interval '3 seconds' END
FROM demo_exceptions e JOIN plate_recognition r ON r.facility_id = e.facility_id AND r.event_key = 'demo-exception-' || e.seq
CROSS JOIN judgment_policy p WHERE p.effective_to IS NULL;

INSERT INTO violation_action (entry_id, acted_at, actor_id, action_type, note, review_status, review_result)
SELECT entry_id, reviewed_at, reviewed_by, CASE WHEN review_status = 'DONE' THEN 'REDISINFECT' ELSE 'OTHER' END,
       CASE WHEN review_status = 'DONE' THEN '재소독 안내 및 확인 완료' ELSE '차량 및 시설 담당자 확인 중' END,
       review_status, review_result
FROM vehicle_entry WHERE violation_type IS NOT NULL AND review_status IN ('IN_PROGRESS','DONE');

INSERT INTO certificate_reprint (disinfection_id, reason, actor_id, printed_at)
SELECT d.disinfection_id, '운전자 요청', d.confirmed_by, d.certificate_at+interval '10 minutes'
FROM disinfection d CROSS JOIN demo_context c
WHERE d.disinfection_id%53 = 0 AND d.certificate_at+interval '10 minutes' < c.as_of;

-- 시연 알림은 최근 탐지 6건과 운영 관련 4건으로 제한한다.
INSERT INTO notification (facility_id, category, severity, title, message, target_type, target_id, created_at, audience)
SELECT e.facility_id, 'VIOLATION', 'WARNING',
       CASE e.violation_type WHEN 'UNREGISTERED' THEN '미등록 차량 농장 진입 감지' ELSE '소독필증 미확인 차량 감지' END,
       f.facility_name || ' 진입 차량의 방역 이력을 확인해 주세요.', 'VIOLATION', e.entry_id,
       e.violation_detected_at, 'CONTROL'
FROM vehicle_entry e JOIN facility f USING (facility_id)
WHERE e.violation_type IS NOT NULL AND e.review_status IN ('PENDING','IN_PROGRESS')
ORDER BY e.violation_detected_at DESC LIMIT 6;

INSERT INTO notification (facility_id, category, severity, title, message, target_type, target_id, created_at, audience)
SELECT f.facility_id, 'FACILITY', 'INFO', '거점소독시설 운영 안내', '차량 진입 및 소독 이력을 확인해 주세요.',
       'FACILITY', f.facility_id, c.as_of-(f.region_no+2)*interval '1 hour', 'FACILITY'
FROM demo_facilities f CROSS JOIN demo_context c WHERE f.region_no BETWEEN 1 AND 3 AND f.site_no = 1
UNION ALL
SELECT NULL, 'REPORT', 'INFO', '일일 방역 현황 확인', '전국 방역 현황과 미확인 차량을 확인해 주세요.',
       NULL, NULL, c.as_of-interval '4 hours', 'CONTROL' FROM demo_context c;

-- 스키마 제약과 경로 시설 연결, 데이터 규모를 적재 전에 검증한다.
DO $$
BEGIN
    IF (SELECT count(*) FROM vehicle) <> 4000 OR (SELECT count(*) FROM facility) <> 102
        OR (SELECT count(*) FROM demo_drivers) <> 2800 OR (SELECT count(*) FROM demo_journeys) <> 6129
        OR (SELECT count(DISTINCT vehicle_id) FROM gps_track) <> 130 OR (SELECT count(*) FROM notification) <> 10 THEN
        RAISE EXCEPTION '시연 데이터 수가 예상과 다릅니다.';
    END IF;
    IF EXISTS (
        SELECT 1 FROM demo_entry_ids e JOIN facility f ON f.facility_id = e.facility_id
        WHERE e.road_trip AND NOT EXISTS (
            SELECT 1 FROM gps_track g WHERE g.vehicle_id = e.vehicle_id AND g.recorded_at = e.occurred_at
                AND g.latitude = f.latitude AND g.longitude = f.longitude
        )
    ) THEN
        RAISE EXCEPTION 'GPS 지점과 시설 출입 기록이 연결되지 않았습니다.';
    END IF;
    IF EXISTS (SELECT 1 FROM equipment) THEN
        RAISE EXCEPTION '시연용 설비 데이터가 존재합니다.';
    END IF;
END $$;

COMMIT;
