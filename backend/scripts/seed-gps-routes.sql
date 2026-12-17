-- 기본 로컬 시드 적용 후 실행하는 차량 이동 경로 조회용 합성 데이터.
\set ON_ERROR_STOP on
\encoding UTF8
BEGIN;
SET LOCAL TIME ZONE 'Asia/Seoul';

DO $$
BEGIN
    IF inet_server_addr() IS NOT NULL AND inet_server_addr() NOT IN ('127.0.0.1', '::1') THEN
        RAISE EXCEPTION '이 스크립트는 로컬 PostgreSQL에서만 실행할 수 있습니다.';
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM user_account WHERE login_id = 'seed.control' AND organization_name = 'BIONEX 로컬 시드'
    ) OR NOT EXISTS (SELECT 1 FROM vehicle WHERE registration_no = 'SEED-REG-0001')
       OR NOT EXISTS (SELECT 1 FROM judgment_policy WHERE effective_to IS NULL) THEN
        RAISE EXCEPTION 'scripts/seed-local.sql을 먼저 실행하세요.';
    END IF;
END $$;

SELECT pg_advisory_xact_lock(284520261214);

CREATE TEMP TABLE route_demo ON COMMIT DROP AS
SELECT * FROM (VALUES
    (1, '논공읍', '현풍읍', 'VT01', '시설방문', TIME '09:40', true),
    (2, '유가읍', '구지읍', 'VT02', '시설방문', TIME '10:30', false),
    (3, '화원읍', '옥포읍', 'VT03', '정기운행', TIME '11:20', true)
) AS r(route_no, origin, destination, vehicle_type, route_type, departure_time, disinfected);

CREATE TEMP TABLE route_demo_point (
    route_no integer,
    elapsed_seconds integer,
    latitude numeric(9,6),
    longitude numeric(9,6),
    speed_kmh numeric(6,2),
    PRIMARY KEY (route_no, elapsed_seconds)
) ON COMMIT DROP;

-- OpenStreetMap 도로 형상(https://www.openstreetmap.org/copyright)을 OSRM으로 조회했다.
-- 차량·시설·시각·속도는 시연용이며, 도로 위 좌표를 경로 순서대로 저장한다.
INSERT INTO route_demo_point VALUES
    (1, 0, 35.774327, 128.431591, 0),
    (1, 42, 35.773664, 128.430292, 11.9),
    (1, 75, 35.774937, 128.429310, 18.2),
    (1, 100, 35.776211, 128.428327, 24.0),
    (1, 120, 35.777484, 128.427345, 30.0),
    (1, 140, 35.776544, 128.425498, 35.4),
    (1, 158, 35.775603, 128.423650, 39.4),
    (1, 173, 35.774663, 128.421803, 47.2),
    (1, 191, 35.773649, 128.419879, 41.4),
    (1, 207, 35.772635, 128.417955, 46.6),
    (1, 225, 35.771622, 128.416030, 41.4),
    (1, 240, 35.770608, 128.414106, 49.7),
    (1, 257, 35.769594, 128.412182, 43.8),
    (1, 271, 35.769017, 128.410783, 36.4),
    (1, 283, 35.768440, 128.409385, 42.5),
    (1, 289, 35.768076, 128.408816, 39.2),
    (1, 299, 35.767274, 128.407841, 45.1),
    (1, 311, 35.766471, 128.406866, 37.6),
    (1, 328, 35.765151, 128.405077, 46.2),
    (1, 348, 35.763830, 128.403289, 39.3),
    (1, 365, 35.762510, 128.401500, 46.2),
    (1, 384, 35.761189, 128.399711, 41.3),
    (1, 393, 35.760245, 128.398990, 49.3),
    (1, 402, 35.759366, 128.398617, 41.3),
    (1, 410, 35.758407, 128.398512, 48.1),
    (1, 420, 35.757386, 128.398620, 40.9),
    (1, 428, 35.756660, 128.398828, 37.2),
    (1, 441, 35.755351, 128.399416, 42.8),
    (1, 460, 35.753758, 128.400554, 38.7),
    (1, 475, 35.752398, 128.401862, 46.0),
    (1, 493, 35.751038, 128.403171, 38.3),
    (1, 503, 35.750165, 128.404106, 46.3),
    (1, 515, 35.749301, 128.405169, 40.7),
    (1, 525, 35.748436, 128.406232, 48.9),
    (1, 540, 35.747220, 128.407387, 40.9),
    (1, 553, 35.746004, 128.408543, 47.2),
    (1, 573, 35.744501, 128.410374, 42.3),
    (1, 590, 35.742998, 128.412206, 49.7),
    (1, 598, 35.742416, 128.413012, 43.8),
    (1, 606, 35.742004, 128.413726, 35.6),
    (1, 622, 35.741209, 128.415718, 45.1),
    (1, 633, 35.740602, 128.416716, 36.8),
    (1, 650, 35.739201, 128.418261, 44.2),
    (1, 669, 35.737799, 128.419805, 39.6),
    (1, 685, 35.736398, 128.421350, 47.0),
    (1, 704, 35.734996, 128.422894, 39.6),
    (1, 717, 35.733936, 128.424277, 47.5),
    (1, 732, 35.732875, 128.425661, 41.2),
    (1, 745, 35.731815, 128.427044, 47.5),
    (1, 758, 35.730987, 128.428369, 41.8),
    (1, 769, 35.730288, 128.429718, 47.3),
    (1, 781, 35.729589, 128.431067, 43.3),
    (1, 789, 35.729109, 128.431790, 37.9),
    (1, 798, 35.728394, 128.432595, 43.1),
    (1, 815, 35.727077, 128.433794, 38.5),
    (1, 830, 35.725760, 128.434994, 43.7),
    (1, 847, 35.724443, 128.436193, 38.5),
    (1, 853, 35.723783, 128.436599, 49.1),
    (1, 859, 35.723211, 128.436717, 38.6),
    (1, 869, 35.722026, 128.436724, 47.3),
    (1, 881, 35.720842, 128.436732, 39.4),
    (1, 895, 35.719153, 128.436622, 48.3),
    (1, 911, 35.717463, 128.436512, 42.2),
    (1, 925, 35.715774, 128.436402, 48.3),
    (1, 942, 35.713991, 128.436458, 41.9),
    (1, 961, 35.712208, 128.436514, 37.5),
    (1, 977, 35.710424, 128.436570, 44.5),
    (1, 996, 35.708641, 128.436626, 37.5),
    (1, 1007, 35.707438, 128.436921, 44.5),
    (1, 1028, 35.705542, 128.437748, 38.3),
    (1, 1045, 35.703646, 128.438574, 47.3),
    (1, 1065, 35.701750, 128.439401, 40.2),
    (1, 1069, 35.701241, 128.439365, 50.9),
    (1, 1081, 35.700149, 128.438666, 41.0),
    (1, 1085, 35.699731, 128.438562, 42.6),
    (1, 1088, 35.699387, 128.438629, 46.4),
    (1, 1100, 35.697982, 128.439198, 49.2),
    (1, 1117, 35.696121, 128.439219, 43.7),
    (1, 1128, 35.695848, 128.440417, 36.8),
    (1, 1138, 35.695750, 128.441640, 40.0),
    (1, 1150, 35.695819, 128.443009, 37.2),
    (1, 1175, 35.696410, 128.445201, 30.1),
    (1, 1191, 35.696618, 128.446348, 23.9),
    (1, 1219, 35.696790, 128.447889, 18.1),
    (1, 1223, 35.696914, 128.447875, 0),
    (2, 0, 35.704102, 128.453508, 0),
    (2, 36, 35.703855, 128.454806, 12.0),
    (2, 52, 35.703131, 128.454645, 18.4),
    (2, 55, 35.703016, 128.454518, 20.6),
    (2, 61, 35.702855, 128.453966, 31.8),
    (2, 66, 35.702476, 128.454348, 39.2),
    (2, 69, 35.702198, 128.454470, 39.3),
    (2, 71, 35.701988, 128.454449, 42.1),
    (2, 76, 35.701462, 128.454250, 44.0),
    (2, 84, 35.700808, 128.453254, 52.0),
    (2, 95, 35.699923, 128.452227, 44.2),
    (2, 106, 35.698902, 128.453540, 53.7),
    (2, 113, 35.698270, 128.454204, 47.5),
    (2, 130, 35.696642, 128.454774, 39.8),
    (2, 139, 35.696274, 128.453625, 44.6),
    (2, 147, 35.695900, 128.452799, 38.4),
    (2, 156, 35.695272, 128.451716, 48.1),
    (2, 166, 35.694550, 128.450838, 40.6),
    (2, 177, 35.693401, 128.449963, 49.1),
    (2, 191, 35.692041, 128.449288, 41.9),
    (2, 197, 35.691308, 128.449107, 49.8),
    (2, 216, 35.689164, 128.449085, 45.1),
    (2, 223, 35.689168, 128.447923, 54.0),
    (2, 230, 35.689396, 128.446960, 46.6),
    (2, 246, 35.687353, 128.446833, 51.1),
    (2, 264, 35.685311, 128.446706, 45.4),
    (2, 284, 35.683268, 128.446579, 40.8),
    (2, 301, 35.681225, 128.446452, 48.1),
    (2, 321, 35.679183, 128.446325, 40.8),
    (2, 338, 35.677140, 128.446198, 48.1),
    (2, 350, 35.675851, 128.446286, 43.0),
    (2, 360, 35.674637, 128.446560, 49.3),
    (2, 371, 35.673423, 128.446835, 44.8),
    (2, 379, 35.672435, 128.446975, 49.7),
    (2, 381, 35.672219, 128.446916, 44.2),
    (2, 394, 35.671183, 128.445344, 50.6),
    (2, 409, 35.670146, 128.443773, 43.9),
    (2, 424, 35.668812, 128.441996, 52.4),
    (2, 437, 35.668199, 128.440303, 46.4),
    (2, 452, 35.667586, 128.438611, 40.2),
    (2, 458, 35.667481, 128.437787, 45.3),
    (2, 470, 35.667524, 128.436296, 40.5),
    (2, 480, 35.667566, 128.434805, 48.6),
    (2, 495, 35.667161, 128.432969, 41.3),
    (2, 510, 35.666314, 128.430964, 49.0),
    (2, 524, 35.665565, 128.429416, 41.9),
    (2, 536, 35.664816, 128.427868, 48.8),
    (2, 549, 35.664067, 128.426320, 45.1),
    (2, 556, 35.663741, 128.425288, 51.5),
    (2, 563, 35.663561, 128.424307, 46.8),
    (2, 570, 35.663492, 128.423215, 50.9),
    (2, 584, 35.663532, 128.421223, 46.3),
    (2, 600, 35.663572, 128.419231, 40.5),
    (2, 610, 35.663559, 128.417755, 48.1),
    (2, 613, 35.663499, 128.417398, 39.6),
    (2, 629, 35.661564, 128.417406, 48.3),
    (2, 647, 35.659629, 128.417415, 42.9),
    (2, 663, 35.657694, 128.417423, 48.3),
    (2, 681, 35.655759, 128.417432, 42.9),
    (2, 686, 35.655760, 128.416642, 51.4),
    (2, 689, 35.655867, 128.416199, 50.1),
    (2, 690, 35.655982, 128.416180, 46.3),
    (2, 691, 35.655992, 128.416023, 51.3),
    (2, 695, 35.656208, 128.415814, 27.5),
    (2, 705, 35.656756, 128.415515, 24.0),
    (2, 707, 35.656710, 128.415391, 22.2),
    (2, 759, 35.655336, 128.414484, 0),
    (3, 0, 35.802996, 128.500748, 0),
    (3, 39, 35.804063, 128.500140, 12.0),
    (3, 59, 35.804515, 128.501073, 17.6),
    (3, 85, 35.805093, 128.502877, 24.2),
    (3, 88, 35.805240, 128.503066, 28.3),
    (3, 108, 35.804683, 128.501012, 35.2),
    (3, 127, 35.803663, 128.498956, 41.2),
    (3, 138, 35.803272, 128.497433, 47.2),
    (3, 149, 35.802881, 128.495911, 47.2),
    (3, 163, 35.801604, 128.494111, 55.4),
    (3, 177, 35.800696, 128.492315, 49.1),
    (3, 188, 35.799778, 128.490902, 53.4),
    (3, 200, 35.798859, 128.489489, 49.0),
    (3, 202, 35.798713, 128.489369, 35.1),
    (3, 216, 35.797610, 128.487661, 50.6),
    (3, 232, 35.796506, 128.485952, 44.3),
    (3, 239, 35.796033, 128.485100, 47.9),
    (3, 252, 35.795357, 128.483480, 45.5),
    (3, 263, 35.794681, 128.481860, 53.8),
    (3, 279, 35.793784, 128.479874, 46.1),
    (3, 293, 35.792888, 128.477888, 52.7),
    (3, 309, 35.791991, 128.475902, 46.1),
    (3, 318, 35.791553, 128.474523, 53.5),
    (3, 328, 35.791115, 128.473144, 48.1),
    (3, 343, 35.790269, 128.470926, 53.1),
    (3, 360, 35.789424, 128.468709, 46.8),
    (3, 367, 35.789315, 128.467849, 40.4),
    (3, 380, 35.789473, 128.466407, 36.4),
    (3, 389, 35.789457, 128.465543, 31.2),
    (3, 396, 35.789355, 128.465049, 23.7),
    (3, 443, 35.788460, 128.462661, 18.2),
    (3, 465, 35.788956, 128.462143, 0);

CREATE TEMP TABLE route_demo_site ON COMMIT DROP AS
SELECT r.route_no, endpoint.direction, '[경로시드] ' || endpoint.site_name AS facility_name,
       '대구광역시 달성군 ' || endpoint.place AS address, endpoint.facility_type, p.latitude, p.longitude
FROM route_demo r
CROSS JOIN LATERAL (VALUES
    ('OUT', r.origin, r.origin || ' 모의 거점소독시설', 'DISINFECTION_HUB', 0),
    ('IN', r.destination, r.destination || ' 모의 축산시설', 'LIVESTOCK_FACILITY',
        (SELECT max(elapsed_seconds) FROM route_demo_point WHERE route_no = r.route_no))
) AS endpoint(direction, place, site_name, facility_type, elapsed_seconds)
JOIN route_demo_point p USING (route_no, elapsed_seconds);

INSERT INTO facility (facility_type, facility_subtype, facility_name, address, latitude, longitude, region)
SELECT s.facility_type, CASE WHEN s.direction = 'IN' THEN 'FARM' END, s.facility_name,
       s.address, s.latitude, s.longitude, '대구 달성군'
FROM route_demo_site s
WHERE NOT EXISTS (SELECT 1 FROM facility f WHERE f.facility_name = s.facility_name AND f.address = s.address);

INSERT INTO vehicle (owner_user_id, plate_no, vehicle_type, registration_no, home_facility_id,
                     memo, vehicle_class, registered_at)
SELECT base.owner_user_id, '가상경로' || lpad(r.route_no::text, 2, '0'), r.vehicle_type,
       'SEED-GPS-ROUTE-' || r.route_no, f.facility_id, '[경로시드] 합성 등록 차량', 'TRUCK', current_date - 1
FROM route_demo r
JOIN route_demo_site s ON s.route_no = r.route_no AND s.direction = 'OUT'
JOIN facility f ON f.facility_name = s.facility_name AND f.address = s.address
CROSS JOIN (SELECT owner_user_id FROM vehicle WHERE registration_no = 'SEED-REG-0001') base
ON CONFLICT (registration_no) DO NOTHING;

-- 오전 시연 운행을 기본으로 하되, 더 일찍 실행하면 현재 시각까지 종료 가능한 운행을 적재한다.
CREATE TEMP TABLE route_demo_trip ON COMMIT DROP AS
WITH duration AS (
    SELECT route_no, max(elapsed_seconds) * interval '1 second' AS driving_time
    FROM route_demo_point GROUP BY route_no
)
SELECT r.*, v.vehicle_id, v.plate_no, t.departed_at, t.departed_at + d.driving_time AS arrived_at,
       'SEED-GPS-' || r.route_no || '-' || to_char(current_date, 'YYYYMMDD') AS trip_code
FROM route_demo r
JOIN duration d USING (route_no)
JOIN vehicle v ON v.registration_no = 'SEED-GPS-ROUTE-' || r.route_no
CROSS JOIN LATERAL (
    SELECT greatest(current_date::timestamptz, least((current_date + r.departure_time)::timestamptz,
                    date_trunc('second', now()) - d.driving_time - interval '5 seconds')) AS departed_at
) t
WHERE t.departed_at + d.driving_time + interval '5 seconds' <= now()
  AND NOT EXISTS (
      SELECT 1 FROM gps_track g
      WHERE g.vehicle_id = v.vehicle_id AND g.source = 'MOCK'
        AND g.recorded_at >= current_date AND g.recorded_at < current_date + 1
  );

INSERT INTO gps_track (vehicle_id, latitude, longitude, recorded_at, received_at, speed_kmh, source,
                       position_address, route_type)
SELECT t.vehicle_id, p.latitude, p.longitude, t.departed_at + p.elapsed_seconds * interval '1 second',
       t.departed_at + (p.elapsed_seconds + 2) * interval '1 second', p.speed_kmh, 'MOCK',
       '대구 달성군 ' || t.origin || ' → ' || t.destination, t.route_type
FROM route_demo_trip t JOIN route_demo_point p USING (route_no);

CREATE TEMP TABLE route_demo_event ON COMMIT DROP AS
SELECT t.*, s.direction, f.facility_id,
       CASE WHEN s.direction = 'OUT' THEN t.departed_at ELSE t.arrived_at END AS occurred_at
FROM route_demo_trip t
JOIN route_demo_site s USING (route_no)
JOIN facility f ON f.facility_name = s.facility_name AND f.address = s.address;

INSERT INTO disinfection (vehicle_id, plate_no, facility_id, started_at, completed_at, valid_until,
                          disinfection_note, certificate_no, certificate_at, vehicle_type)
SELECT e.vehicle_id, e.plate_no, e.facility_id, e.occurred_at - interval '8 minutes',
       e.occurred_at - interval '2 minutes',
       e.occurred_at - interval '2 minutes' + p.disinfect_valid_hours * interval '1 hour',
       '[경로시드] 출발 전 모의 소독', e.trip_code, e.occurred_at - interval '1 minute', e.vehicle_type
FROM route_demo_event e CROSS JOIN judgment_policy p
WHERE e.direction = 'OUT' AND e.disinfected AND p.effective_to IS NULL;

INSERT INTO plate_recognition (facility_id, camera_code, recognized_at, recognized_plate,
                               confidence, result, event_key)
SELECT facility_id, 'SEED-GPS-ROUTE', occurred_at, plate_no, 0.98, 'SUCCESS', trip_code || '-' || direction
FROM route_demo_event;

INSERT INTO vehicle_entry (recognition_id, facility_id, vehicle_id, plate_no, attempted_at, entry_direction,
                           judgment, judgment_reason, disinfection_id, judged_at, policy_id, gate_command,
                           entry_result, entry_result_at, review_status, route_type)
SELECT r.recognition_id, e.facility_id, e.vehicle_id, e.plate_no, e.occurred_at, e.direction,
       CASE WHEN e.disinfected THEN 'FULFILLED' ELSE 'UNFULFILLED' END,
       CASE WHEN e.disinfected THEN 'DISINFECT_OK' ELSE 'NO_RECORD' END,
       d.disinfection_id, e.occurred_at + interval '1 second', p.policy_id,
       CASE WHEN e.direction = 'IN' AND NOT e.disinfected THEN 'HOLD' ELSE 'OPEN' END,
       CASE WHEN e.direction = 'IN' AND NOT e.disinfected THEN 'NOT_ENTERED' ELSE 'ENTERED' END,
       e.occurred_at + interval '4 seconds',
       CASE WHEN e.direction = 'IN' AND NOT e.disinfected THEN 'PENDING' ELSE 'NONE' END, e.route_type
FROM route_demo_event e
JOIN plate_recognition r ON r.facility_id = e.facility_id AND r.event_key = e.trip_code || '-' || e.direction
LEFT JOIN disinfection d ON d.certificate_no = e.trip_code
CROSS JOIN judgment_policy p
WHERE p.effective_to IS NULL;

SELECT v.vehicle_id, v.plate_no, count(g.track_id) AS points, min(g.recorded_at) AS departed_at,
       max(g.recorded_at) AS arrived_at
FROM vehicle v
JOIN gps_track g ON g.vehicle_id = v.vehicle_id AND g.source = 'MOCK'
WHERE v.registration_no LIKE 'SEED-GPS-ROUTE-%'
  AND g.recorded_at >= current_date AND g.recorded_at < current_date + 1
GROUP BY v.vehicle_id, v.plate_no
ORDER BY v.plate_no;

COMMIT;
