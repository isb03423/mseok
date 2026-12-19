-- 로컬 개발용 BIONEX 합성 데이터. 실행 환경과 시드 범위는 README 참조.
\set ON_ERROR_STOP on
\encoding UTF8
BEGIN;
SET LOCAL TIME ZONE 'Asia/Seoul';

DO $$
BEGIN
    IF inet_server_addr() IS NOT NULL AND inet_server_addr() NOT IN ('127.0.0.1', '::1') THEN
        RAISE EXCEPTION '이 스크립트는 로컬 PostgreSQL에서만 실행할 수 있습니다.';
    END IF;
END $$;

SELECT pg_advisory_xact_lock(284520261214);
SELECT EXISTS (
    SELECT 1 FROM user_account WHERE login_id = 'seed.control' AND organization_name = 'BIONEX 로컬 시드'
) AS already_seeded \gset
\if :already_seeded
    \echo 'BIONEX local seed already loaded.'
    COMMIT;
    \quit
\endif

\set seed_password_hash ''
\getenv seed_password_hash BIONEX_SEED_PASSWORD_HASH
CREATE TEMP TABLE seed_context ON COMMIT DROP AS
SELECT date_trunc('second', now()) AS as_of, :'seed_password_hash' AS password_hash;
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM seed_context WHERE password_hash ~ '^[$]2[aby][$][0-9]{2}[$][./A-Za-z0-9]{53}$') THEN
        RAISE EXCEPTION 'BIONEX_SEED_PASSWORD_HASH에 로컬용 BCrypt 해시를 설정하세요.';
    END IF;
END $$;

-- 거점 12곳, 통제초소 12곳, 축산시설 12곳. 시설 목록·지도·관할 테스트에 사용한다.
WITH points AS (
    SELECT n, (n - 1) % 12 AS district, lpad(n::text, 2, '0') AS code,
           CASE WHEN n <= 12 THEN 'DISINFECTION_HUB'
                WHEN n <= 24 THEN 'CHECKPOINT' ELSE 'LIVESTOCK_FACILITY' END AS kind
    FROM generate_series(1, 36) AS g(n)
)
INSERT INTO facility (facility_type, facility_subtype, is_high_risk, facility_name, address,
                      latitude, longitude, region, is_active, inspection_in_progress, last_inspected_date)
SELECT kind, CASE WHEN n > 24 THEN (ARRAY['FARM','SLAUGHTERHOUSE','MANURE_PLANT','FEED_MILL'])[(n-25)%4+1] END,
       n > 24 AND (n-25)%4 IN (1,2),
       '[시드] ' || CASE kind WHEN 'DISINFECTION_HUB' THEN '거점소독시설'
                         WHEN 'CHECKPOINT' THEN '통제초소' ELSE '축산시설' END || ' ' || code,
       'BIONEX 합성 주소 ' || code,
       35.12 + district * 0.15 + n * 0.0021, 126.22 + district * 0.13 + n * 0.0032,
       (ARRAY['경기','충남','전북','경북','전남','경남'])[district/2+1],
       n NOT IN (18,31), n IN (4,10,23), CURRENT_DATE - (n * 3 % 53)
FROM points;

CREATE TEMP TABLE seed_facilities ON COMMIT DROP AS
SELECT right(address, 2)::int AS seq, f.*
FROM facility f
WHERE address ~ '^BIONEX 합성 주소 (0[1-9]|[12][0-9]|3[0-6])$'
  AND facility_name LIKE '[시드] %';
CREATE UNIQUE INDEX ON seed_facilities(seq);

INSERT INTO user_account (login_id, password_hash, user_name, role, organization_name, phone,
                          is_active, created_at, updated_at)
SELECT item.login, ctx.password_hash, item.name, 'CONTROL_ADMIN', 'BIONEX 로컬 시드', item.phone,
       item.active, ctx.as_of - interval '120 days', ctx.as_of
FROM seed_context ctx,
     (VALUES ('seed.control','테스트 통합관리자','01000009001',true),
             ('seed.control02','테스트 통합관리자 02','01000009002',true),
             ('seed.disabled','테스트 비활성 관리자','01000009003',false)) item(login,name,phone,active);

INSERT INTO user_account (login_id, password_hash, user_name, role, facility_id, organization_name, phone,
                          created_at, updated_at)
SELECT 'seed.hub' || lpad(f.seq::text,2,'0'), ctx.password_hash, '테스트 거점관리자 ' || f.seq,
       'HUB_ADMIN', f.facility_id, f.facility_name, '010000091' || lpad(f.seq::text,2,'0'),
       ctx.as_of - interval '120 days', ctx.as_of
FROM seed_facilities f CROSS JOIN seed_context ctx WHERE f.seq <= 12;

INSERT INTO user_account (user_name, role, organization_name, phone, is_active, created_at, updated_at)
SELECT '테스트운전자 ' || lpad(n::text,3,'0'), 'DRIVER', 'BIONEX 로컬 시드',
       '0100000' || lpad((n-1)::text,4,'0'), n % 173 <> 0,
       ctx.as_of - interval '120 days', ctx.as_of
FROM generate_series(1,800) AS g(n) CROSS JOIN seed_context ctx;

CREATE TEMP TABLE seed_drivers ON COMMIT DROP AS
SELECT right(phone,4)::int + 1 AS seq, user_id, user_name, phone
FROM user_account WHERE role = 'DRIVER' AND organization_name = 'BIONEX 로컬 시드';
CREATE UNIQUE INDEX ON seed_drivers(seq);

CREATE TEMP TABLE seed_hub_admins ON COMMIT DROP AS
SELECT f.seq, u.user_id, u.user_name
FROM seed_facilities f JOIN user_account u USING (facility_id)
WHERE u.login_id = 'seed.hub' || lpad(f.seq::text,2,'0');
CREATE UNIQUE INDEX ON seed_hub_admins(seq);

INSERT INTO judgment_policy (disinfect_valid_hours, redisinfect_window_hours, min_confidence,
                             duplicate_window_sec, effective_from, created_by)
SELECT 24, 72, 0.80, 10,
       CASE WHEN EXISTS (SELECT 1 FROM judgment_policy) THEN ctx.as_of ELSE ctx.as_of - interval '120 days' END,
       u.user_id
FROM seed_context ctx CROSS JOIN user_account u
WHERE u.login_id = 'seed.control'
  AND NOT EXISTS (SELECT 1 FROM judgment_policy WHERE effective_to IS NULL);

CREATE TEMP TABLE seed_policy ON COMMIT DROP AS
SELECT policy_id, disinfect_valid_hours AS valid_hours
FROM judgment_policy WHERE effective_to IS NULL;

INSERT INTO vehicle (owner_user_id, plate_no, vehicle_type, registration_no, home_facility_id, status,
                     registered_at, memo, vehicle_class, created_at, updated_at)
SELECT d.user_id, '가상99가' || lpad(n::text,4,'0'), 'VT' || lpad(((n-1)%19+1)::text,2,'0'),
       'SEED-REG-' || lpad(n::text,4,'0'), f.facility_id,
       CASE WHEN n%53 = 0 THEN 'CANCELLED' WHEN n%17 = 0 THEN 'SUSPENDED' ELSE 'ACTIVE' END,
       ctx.as_of - (130 + n%225) * interval '1 day', '[시드] 합성 등록 차량',
       (ARRAY['TRUCK','VAN','TRAILER','OTHER'])[(n-1)%4+1],
       ctx.as_of - (130 + n%225) * interval '1 day', ctx.as_of - interval '1 day'
FROM generate_series(1,2400) AS g(n)
JOIN seed_drivers d ON d.seq = (n-1)%800+1
JOIN seed_facilities f ON f.seq = (n-1)%12+1
CROSS JOIN seed_context ctx;

CREATE TEMP TABLE seed_vehicles ON COMMIT DROP AS
SELECT right(registration_no,4)::int AS seq, v.*, d.user_name AS driver_name, d.phone AS driver_phone, f.region
FROM vehicle v JOIN seed_drivers d ON d.user_id = v.owner_user_id
JOIN seed_facilities f ON f.facility_id = v.home_facility_id
WHERE registration_no ~ '^SEED-REG-[0-9]{4}$';
CREATE UNIQUE INDEX ON seed_vehicles(seq);

INSERT INTO driver_vehicle_registration (vehicle_id, applicant_id, ownership_type, company_name,
                                         privacy_consent, consented_at)
SELECT vehicle_id, owner_user_id, CASE WHEN seq%3 = 0 THEN 'COMPANY_OR_OTHER' ELSE 'SELF' END,
       CASE WHEN seq%3 = 0 THEN '테스트운송 ' || region END, true, registered_at
FROM seed_vehicles;

-- 최근 5분, 최근 2시간, 지난 60일을 섞어 실시간 화면과 이력 필터를 함께 확인한다.
CREATE TEMP TABLE seed_visits ON COMMIT DROP AS
WITH samples AS (
    SELECT n AS seq, (n*37 + n/36)%16 AS scenario,
           CASE WHEN n%5 < 3 THEN 1+(n/5)%12
                WHEN n%5 = 3 THEN 13+(n/5)%12 ELSE 25+(n/5)%12 END AS facility_seq,
           CASE WHEN n <= 160 THEN ctx.as_of - (10+n) * interval '1 second'
                WHEN n <= 2200 THEN ctx.as_of - (180+(n*43)%7200) * interval '1 second'
                ELSE ctx.as_of - (7500+(n*523)%5170000) * interval '1 second' END AS attempted_at
    FROM generate_series(1,18000) AS g(n) CROSS JOIN seed_context ctx
)
SELECT s.*, f.facility_id, f.facility_name, f.region, v.vehicle_type, v.driver_name, v.driver_phone,
       CASE WHEN s.scenario IN (13,14) THEN NULL ELSE v.vehicle_id END AS vehicle_id,
       CASE WHEN s.scenario = 13 THEN '가상98나' || lpad((s.seq%10000)::text,4,'0')
            WHEN s.scenario = 14 THEN NULL ELSE v.plate_no END AS plate_no,
       CASE WHEN s.scenario <= 8 THEN 'FULFILLED' WHEN s.scenario <= 12 THEN 'UNFULFILLED'
            ELSE 'NEEDS_CHECK' END AS judgment,
       CASE WHEN s.scenario <= 7 THEN 'DISINFECT_OK' WHEN s.scenario = 8 THEN 'REDISINFECT_OK'
            WHEN s.scenario <= 10 THEN 'NO_RECORD' WHEN s.scenario <= 12 THEN 'EXPIRED'
            WHEN s.scenario = 13 THEN 'UNREGISTERED' WHEN s.scenario = 14 THEN 'RECOGNITION_FAIL'
            ELSE 'NO_REDISINFECT_AFTER_RISK' END AS judgment_reason,
       CASE WHEN s.seq%11 = 0 THEN 'PASS' WHEN s.seq%4 = 0 THEN 'OUT' ELSE 'IN' END AS direction,
       CASE WHEN s.seq%4 = 0 THEN '정기운행' ELSE '시설방문' END AS route_type,
       CASE WHEN s.scenario <= 8 THEN 'OPEN' ELSE 'HOLD' END AS gate_command,
       CASE WHEN s.seq%13 = 0 THEN 'WAITING' WHEN s.seq%29 = 0 THEN 'UNKNOWN'
            WHEN s.scenario <= 8 AND s.seq%19 <> 0 OR s.scenario > 8 AND s.seq%17 = 0 THEN 'ENTERED'
            ELSE 'NOT_ENTERED' END AS entry_result,
       CASE WHEN s.scenario <= 8 THEN 'NONE' WHEN s.seq%3 = 0 THEN 'DONE'
            WHEN s.seq%3 = 1 THEN 'IN_PROGRESS' ELSE 'PENDING' END AS review_status,
       a.user_id AS reviewer_id,
       1 + (s.seq/5)%12 AS disinfect_facility_seq
FROM samples s
JOIN seed_vehicles v ON v.seq = CASE
    WHEN s.scenario <= 12 OR s.scenario = 15 THEN (
        SELECT active.seq FROM seed_vehicles active
        WHERE active.status = 'ACTIVE' AND active.seq >= (s.seq*19+s.seq/31)%2399+1
        ORDER BY active.seq LIMIT 1
    )
    ELSE (s.seq*19+s.seq/31)%2399+1 END
JOIN seed_facilities f ON f.seq = s.facility_seq
JOIN seed_hub_admins a ON a.seq = 1 + (s.facility_seq-1)%12;
CREATE UNIQUE INDEX ON seed_visits(seq);

-- 진입 판정에 사용된 과거 소독 기록과 유효·만료 필증을 저장한다.
INSERT INTO disinfection (vehicle_id, plate_no, facility_id, started_at, completed_at, valid_until,
                          disinfection_note, certificate_no, certificate_at, driver_name, driver_phone,
                          route_from, route_to, confirmed_by, created_at, vehicle_type)
SELECT v.vehicle_id, v.plate_no, f.facility_id, timing.completed_at - interval '3 minutes',
       timing.completed_at, timing.completed_at + p.valid_hours * interval '1 hour',
       '[시드] 진입 전 소독', 'SEED-P-' || v.seq, timing.completed_at + interval '5 seconds',
       v.driver_name, v.driver_phone, f.facility_name, v.facility_name, a.user_id, timing.completed_at, v.vehicle_type
FROM seed_visits v
JOIN seed_facilities f ON f.seq = v.disinfect_facility_seq
JOIN seed_hub_admins a ON a.seq = f.seq
CROSS JOIN seed_policy p
CROSS JOIN LATERAL (SELECT v.attempted_at - CASE
    WHEN v.scenario IN (11,12) THEN (p.valid_hours+3) * interval '1 hour'
    WHEN v.scenario = 15 THEN interval '10 hours'
    ELSE interval '30 minutes' END - v.seq * interval '10 microseconds' AS completed_at) timing
WHERE v.scenario <= 8 OR v.scenario IN (11,12,15);

INSERT INTO plate_recognition (facility_id, camera_code, recognized_at, recognized_plate, confidence, result,
                               corrected_plate, corrected_by, corrected_at, event_key)
SELECT facility_id, 'SEED-CAM-' || lpad(facility_seq::text,2,'0'), attempted_at,
       CASE WHEN scenario = 14 AND seq%2 = 0 THEN NULL
            WHEN scenario = 14 OR seq%43 = 0 THEN '가상97다' || lpad((seq%10000)::text,4,'0') ELSE plate_no END,
       CASE WHEN scenario = 14 AND seq%2 = 0 THEN NULL
            WHEN scenario = 14 THEN 0.45 ELSE 0.90 + (seq%10)*0.01 END,
       CASE WHEN scenario <> 14 THEN 'SUCCESS' WHEN seq%2 = 0 THEN 'FAIL' ELSE 'LOW_CONFIDENCE' END,
       CASE WHEN scenario <> 14 AND seq%43 = 0 THEN plate_no END,
       CASE WHEN scenario <> 14 AND seq%43 = 0 THEN reviewer_id END,
       CASE WHEN scenario <> 14 AND seq%43 = 0 THEN attempted_at + interval '2 seconds' END,
       'seed-v1-visit-' || seq
FROM seed_visits;

-- 고위험 시설 경유 사례의 선행 인식과 출입 이력을 먼저 만든다.
CREATE TEMP TABLE seed_risk_rows ON COMMIT DROP AS
SELECT v.*, f.facility_id AS risk_facility_id, v.attempted_at - interval '3 hours' AS risk_at
FROM seed_visits v JOIN seed_facilities f ON f.seq = 26 + 4*(v.seq%3)
WHERE v.scenario IN (8,15);

INSERT INTO plate_recognition (facility_id, camera_code, recognized_at, recognized_plate, confidence, result, event_key)
SELECT risk_facility_id, 'SEED-CAM-RISK', risk_at, plate_no, 0.96, 'SUCCESS', 'seed-v1-risk-' || seq
FROM seed_risk_rows;

INSERT INTO vehicle_entry (recognition_id, facility_id, vehicle_id, plate_no, attempted_at, entry_direction,
                           judgment, judgment_reason, disinfection_id, judged_at, policy_id, gate_command,
                           entry_result, entry_result_at, reported_gate_command, review_status, route_type)
SELECT r.recognition_id, v.risk_facility_id, v.vehicle_id, v.plate_no, v.risk_at, 'IN',
       CASE WHEN v.scenario = 15 THEN 'FULFILLED' ELSE 'UNFULFILLED' END,
       CASE WHEN v.scenario = 15 THEN 'DISINFECT_OK' ELSE 'NO_RECORD' END, d.disinfection_id,
       v.risk_at, p.policy_id, CASE WHEN v.scenario = 15 THEN 'OPEN' ELSE 'HOLD' END,
       'ENTERED', v.risk_at + interval '3 seconds', 'OPEN',
       CASE WHEN v.scenario = 15 THEN 'NONE' ELSE 'PENDING' END, v.route_type
FROM seed_risk_rows v
JOIN plate_recognition r ON r.facility_id = v.risk_facility_id AND r.event_key = 'seed-v1-risk-' || v.seq
LEFT JOIN disinfection d ON d.certificate_no = 'SEED-P-' || v.seq AND v.scenario = 15
CROSS JOIN seed_policy p;

INSERT INTO vehicle_entry (recognition_id, facility_id, vehicle_id, risk_entry_id, plate_no, attempted_at,
                           entry_direction, judgment, judgment_reason, disinfection_id, judged_at, policy_id,
                           gate_command, entry_result, entry_result_at, reported_gate_command,
                           review_status, reviewed_by, reviewed_at, review_result, review_note, route_type)
SELECT r.recognition_id, v.facility_id, v.vehicle_id, risk.entry_id, v.plate_no, v.attempted_at,
       v.direction, v.judgment, v.judgment_reason, d.disinfection_id, v.attempted_at + interval '1 second',
       p.policy_id, v.gate_command, v.entry_result,
       CASE WHEN v.entry_result <> 'WAITING' THEN v.attempted_at + interval '4 seconds' END,
       CASE WHEN v.entry_result = 'ENTERED' THEN 'OPEN' WHEN v.entry_result = 'NOT_ENTERED' THEN 'HOLD' END,
       v.review_status, CASE WHEN v.review_status IN ('IN_PROGRESS','DONE') THEN v.reviewer_id END,
       CASE WHEN v.review_status IN ('IN_PROGRESS','DONE') THEN v.attempted_at + interval '7 seconds' END,
       CASE WHEN v.review_status = 'DONE' THEN CASE WHEN v.seq%5 = 0 THEN 'FALSE_ALARM' ELSE 'VIOLATION' END END,
       CASE WHEN v.review_status = 'DONE' THEN '[시드] 장비 및 소독기록 확인' END, v.route_type
FROM seed_visits v
JOIN plate_recognition r ON r.facility_id = v.facility_id AND r.event_key = 'seed-v1-visit-' || v.seq
LEFT JOIN disinfection d ON d.certificate_no = 'SEED-P-' || v.seq
LEFT JOIN seed_risk_rows sr ON sr.seq = v.seq AND v.scenario = 15
LEFT JOIN plate_recognition rr ON rr.facility_id = sr.risk_facility_id AND rr.event_key = 'seed-v1-risk-' || v.seq
LEFT JOIN vehicle_entry risk ON risk.recognition_id = rr.recognition_id
CROSS JOIN seed_policy p;

CREATE TEMP TABLE seed_entries ON COMMIT DROP AS
SELECT v.*, e.entry_id, e.review_result
FROM seed_visits v
JOIN plate_recognition r ON r.facility_id = v.facility_id AND r.event_key = 'seed-v1-visit-' || v.seq
JOIN vehicle_entry e USING (recognition_id);
CREATE UNIQUE INDEX ON seed_entries(seq);

INSERT INTO plate_recognition (duplicate_of_id, facility_id, camera_code, recognized_at,
                               recognized_plate, confidence, result, event_key)
SELECT r.recognition_id, r.facility_id, r.camera_code, r.recognized_at + interval '2 seconds',
       r.recognized_plate, r.confidence, 'SUCCESS', 'seed-v1-duplicate-' || e.seq
FROM seed_entries e
JOIN plate_recognition r ON r.facility_id = e.facility_id AND r.event_key = 'seed-v1-visit-' || e.seq
WHERE e.seq%47 = 0 AND r.result = 'SUCCESS';

-- 거점 방문에서 발급한 필증, 발급 전 초안, 재출력 이력을 연결한다.
INSERT INTO disinfection (vehicle_id, plate_no, facility_id, started_at, completed_at, valid_until,
                          disinfection_note, certificate_no, certificate_at, driver_name, driver_phone,
                          route_from, route_to, confirmed_by, created_at, vehicle_type)
SELECT e.vehicle_id, e.plate_no, e.facility_id, e.attempted_at + interval '2 seconds',
       timing.completed_at, timing.completed_at + p.valid_hours * interval '1 hour',
       '[시드] 거점 소독 완료', 'SEED-C-' || e.seq, timing.completed_at + interval '2 seconds',
       e.driver_name, e.driver_phone, '테스트 출발지 ' || e.region, '테스트 도착지 ' || e.region,
       e.reviewer_id, timing.completed_at, e.vehicle_type
FROM seed_entries e
CROSS JOIN seed_context ctx CROSS JOIN seed_policy p
CROSS JOIN LATERAL (SELECT e.attempted_at + interval '30 seconds'
                                            + e.seq * interval '10 microseconds' AS completed_at) timing
WHERE e.facility_seq <= 12 AND e.plate_no IS NOT NULL AND e.seq%3 <> 0
  AND timing.completed_at < ctx.as_of - interval '2 seconds';

INSERT INTO visit_disinfection_draft (entry_id, driver_name, driver_phone, vehicle_type, species_or_cargo,
                                      disinfected_at, route_from, route_to, disinfection_note,
                                      disinfection_zone_type, region_name, issued_disinfection_id, completion_key)
SELECT e.entry_id, e.driver_name, e.driver_phone, e.vehicle_type,
       (ARRAY['사료','축산물','가축','분뇨'])[e.seq%4+1],
       d.completed_at, '테스트 출발지 ' || e.region, '테스트 도착지 ' || e.region,
       CASE WHEN d.disinfection_id IS NULL THEN '[시드] 소독 예정' ELSE '[시드] 소독 완료' END,
       CASE WHEN e.seq%3 = 0 THEN '차량 외부' ELSE '차량 외부 및 바퀴' END, e.region, d.disinfection_id,
       CASE WHEN d.disinfection_id IS NOT NULL THEN 'seed-completion-' || e.seq END
FROM seed_entries e LEFT JOIN disinfection d ON d.certificate_no = 'SEED-C-' || e.seq
WHERE e.facility_seq <= 12 AND e.plate_no IS NOT NULL AND (d.disinfection_id IS NOT NULL OR e.seq%5 <> 0);

INSERT INTO certificate_reprint (disinfection_id, reason, actor_id, printed_at)
SELECT d.disinfection_id, '[시드] 운전자 요청', e.reviewer_id, d.certificate_at + interval '1 minute'
FROM seed_entries e JOIN disinfection d ON d.certificate_no = 'SEED-C-' || e.seq CROSS JOIN seed_context ctx
WHERE e.seq%11 = 0 AND d.certificate_at < ctx.as_of - interval '1 minute';

INSERT INTO violation_action (entry_id, acted_at, actor_id, action_type, note, review_status, review_result)
SELECT e.entry_id, e.attempted_at + interval '6 seconds', e.reviewer_id, 'OTHER',
       '[시드] 장비 기록 검토 시작', 'IN_PROGRESS', NULL
FROM seed_entries e WHERE e.review_status IN ('IN_PROGRESS','DONE')
UNION ALL
SELECT e.entry_id, e.attempted_at + interval '7 seconds', e.reviewer_id,
       CASE WHEN e.review_result = 'FALSE_ALARM' THEN 'OTHER'
            WHEN e.seq%2 = 0 THEN 'REDISINFECT' ELSE 'RESTRICT_ENTRY' END,
       '[시드] 확인 및 조치 완료', 'DONE', e.review_result
FROM seed_entries e WHERE e.review_status = 'DONE';

-- GPS는 실제 위치정보 수집과 분리된 MOCK 자료만 생성한다.
INSERT INTO gps_track (vehicle_id, latitude, longitude, recorded_at, received_at, speed_kmh, source)
SELECT v.vehicle_id, f.latitude + (k+v.seq%18)*0.00031, f.longitude + (k-v.seq%16)*0.00028,
       timing.recorded_at, timing.recorded_at + interval '2 seconds',
       CASE WHEN v.seq%5 = 0 OR (k+v.seq)%13 = 0 THEN 0 ELSE 12 + (v.seq*7+k*11)%75 END,
       'MOCK'
FROM seed_vehicles v JOIN seed_facilities f ON f.facility_id = v.home_facility_id
CROSS JOIN generate_series(0,47) AS g(k) CROSS JOIN seed_context ctx
CROSS JOIN LATERAL (SELECT ctx.as_of - CASE
    WHEN k >= 24 THEN (k-22) * interval '12 hours'
    ELSE (k*4 + CASE WHEN v.seq%7 = 0 THEN 95 ELSE 2+v.seq%15 END) * interval '1 minute'
END AS recorded_at) timing
WHERE v.seq <= 1200;

INSERT INTO equipment (facility_id, equipment_name, installed_at, operating_hours,
                       temperature_min_c, pressure_min_mpa, chemical_min_pct, flow_min_lpm)
SELECT f.facility_id, '[시드] ' || (ARRAY['소독 분사기','약제 펌프','출입구 분무기'])[1+(k-1)%3] || ' ' || k,
       CURRENT_DATE - (160 + 13*k + 21*f.seq), 280 + f.seq*12 + k*78, 5, 0.8, 15, 4
FROM seed_facilities f CROSS JOIN generate_series(1,6) AS g(k) WHERE f.seq <= 12;

CREATE TEMP TABLE seed_equipment ON COMMIT DROP AS
SELECT e.*, f.seq AS facility_seq, right(e.equipment_name,1)::int AS unit
FROM equipment e JOIN seed_facilities f USING (facility_id)
WHERE e.equipment_name LIKE '[시드] %' AND f.seq <= 12;
CREATE UNIQUE INDEX ON seed_equipment(equipment_id);

INSERT INTO equipment_telemetry (equipment_id, measured_at, temperature_c, pressure_mpa,
                                chemical_remain_pct, flow_rate_lpm, operating_status, threshold_exceeded, received_at)
SELECT e.equipment_id, timing.measured_at, 12 + (k*7+e.unit*3)%18 * 0.5,
       CASE sample.status WHEN 'FAULT' THEN 0.18 WHEN 'WARNING' THEN 0.64 WHEN 'STOPPED' THEN 0
            ELSE 1.05 + (e.unit*11+k)%30 * 0.012 END,
       CASE WHEN sample.status = 'WARNING' THEN 10 ELSE 35+(k+e.unit*13)%60 END,
       CASE WHEN sample.status IN ('FAULT','STOPPED') THEN 0 ELSE 6+(k+e.unit)%14 * 0.35 END,
       sample.status, sample.status IN ('FAULT','WARNING','STOPPED'), timing.measured_at + interval '2 seconds'
FROM seed_equipment e
CROSS JOIN generate_series(0,671) AS g(k) CROSS JOIN seed_context ctx
CROSS JOIN LATERAL (SELECT ctx.as_of - interval '1 minute' - k*interval '15 minutes'
                                         - e.unit*interval '2 seconds' AS measured_at) timing
CROSS JOIN LATERAL (SELECT CASE WHEN e.unit = 5 AND k < 32 OR (k+e.unit*19)%131 = 0 THEN 'WARNING'
    WHEN e.unit = 6 AND e.facility_seq%2 = 0 AND k < 16 THEN 'FAULT'
    WHEN e.unit = 6 AND e.facility_seq%2 = 1 AND k < 8 THEN 'STOPPED' ELSE 'NORMAL' END AS status) sample;

INSERT INTO equipment_prediction_snapshot (equipment_id, telemetry_through, predicted_status,
    predicted_failure_date, remaining_life_days, risk_level, calculated_at)
SELECT e.equipment_id, max(t.measured_at),
       CASE e.unit WHEN 6 THEN 'PREDICTED_FAILURE' WHEN 5 THEN 'WARNING' ELSE 'NORMAL' END,
       CURRENT_DATE + CASE e.unit WHEN 6 THEN 3 WHEN 5 THEN 17 ELSE 60+e.facility_seq END,
       CASE e.unit WHEN 6 THEN 3 WHEN 5 THEN 17 ELSE 60+e.facility_seq END,
       CASE e.unit WHEN 6 THEN 'HIGH' WHEN 5 THEN 'MEDIUM' ELSE 'LOW' END,
       ctx.as_of - interval '10 seconds'
FROM seed_equipment e JOIN equipment_telemetry t USING (equipment_id) CROSS JOIN seed_context ctx
GROUP BY e.equipment_id, e.unit, e.facility_seq, ctx.as_of;

INSERT INTO equipment_inspection_plan (equipment_id, scheduled_date, assignee_name, note, status,
                                       created_by, created_at)
SELECT e.equipment_id, CURRENT_DATE + 1 + (e.unit+e.facility_seq)%25, a.user_name,
       '[시드] 정기 압력 및 분사 상태 점검', 'SCHEDULED', a.user_id, ctx.as_of - interval '1 day'
FROM seed_equipment e JOIN seed_hub_admins a ON a.seq = e.facility_seq CROSS JOIN seed_context ctx;

INSERT INTO equipment_maintenance (equipment_id, performed_date, work_description, result, created_by, created_at)
SELECT e.equipment_id, CURRENT_DATE - k*17 - e.unit, work.item, work.result, a.user_id,
       ctx.as_of - (k*17+e.unit) * interval '1 day'
FROM seed_equipment e JOIN seed_hub_admins a ON a.seq = e.facility_seq
CROSS JOIN seed_context ctx
CROSS JOIN (VALUES (1,'[시드] 분사 노즐 청소','COMPLETED'),
                   (2,'[시드] 압력 센서 보정','COMPLETED'),
                   (3,'[시드] 펌프 연결부 점검','FOLLOW_UP')) work(k,item,result);

INSERT INTO notification (facility_id, category, severity, title, message, target_type, target_id, created_at, audience)
SELECT e.facility_id, 'VIOLATION', CASE WHEN e.entry_result = 'ENTERED' THEN 'CRITICAL' ELSE 'WARNING' END,
       CASE e.judgment_reason WHEN 'UNREGISTERED' THEN '[시드] 미등록 차량 감지'
            WHEN 'NO_RECORD' THEN '[시드] 소독 이력 없음'
            WHEN 'EXPIRED' THEN '[시드] 소독필증 유효기간 만료'
            ELSE '[시드] 위험시설 방문 후 재소독 미이행' END,
       '합성 차량 출입 이벤트에서 추가 확인이 필요한 사례입니다.',
       'VIOLATION', e.entry_id, e.attempted_at + interval '2 seconds',
       CASE WHEN e.judgment_reason = 'UNREGISTERED' THEN 'FACILITY' ELSE 'CONTROL' END
FROM seed_entries e WHERE e.review_status <> 'NONE'
    AND (e.judgment_reason = 'UNREGISTERED' OR (e.facility_seq > 12
         AND (e.judgment_reason IN ('NO_RECORD', 'EXPIRED')
              OR (e.judgment_reason = 'NO_REDISINFECT_AFTER_RISK' AND EXISTS (
                  SELECT 1 FROM seed_risk_rows r
                  WHERE r.seq = e.seq AND r.risk_facility_id <> e.facility_id
              )))));

INSERT INTO notification (facility_id, category, severity, title, message, target_type, target_id, created_at)
SELECT e.facility_id, 'EQUIPMENT', CASE WHEN e.unit = 6 THEN 'CRITICAL' ELSE 'WARNING' END,
       '[시드] 설비 계측 점검 요청', '합성 계측값의 상태 변화가 있었습니다.',
       'EQUIPMENT', e.equipment_id, ctx.as_of - (e.unit+e.facility_seq) * interval '10 minutes'
FROM seed_equipment e CROSS JOIN seed_context ctx WHERE e.unit >= 5
UNION ALL
SELECT f.facility_id, 'FACILITY', 'INFO', '[시드] 시설 정기점검 안내', '테스트 시설의 점검 안내입니다.',
       'FACILITY', f.facility_id, ctx.as_of - f.seq * interval '1 hour'
FROM seed_facilities f CROSS JOIN seed_context ctx
UNION ALL
SELECT v.home_facility_id, 'GPS', 'WARNING', '[시드] 모의 GPS 신호 확인', '합성 차량의 GPS 수신 간격을 확인합니다.',
       'VEHICLE', v.vehicle_id, ctx.as_of - (v.seq%100) * interval '1 minute'
FROM seed_vehicles v CROSS JOIN seed_context ctx WHERE v.seq <= 1200 AND v.seq%7 = 0
UNION ALL
SELECT NULL, 'REPORT', 'INFO', '[시드] 방역 현황 보고서', '테스트용 일별 관제 보고서가 생성되었습니다.',
       NULL, NULL, ctx.as_of - k * interval '1 day'
FROM generate_series(0,13) AS report(k) CROSS JOIN seed_context ctx;

INSERT INTO notification_read (notification_id, user_id, read_at)
SELECT n.notification_id, u.user_id, n.created_at + interval '4 seconds'
FROM notification n CROSS JOIN seed_context ctx
JOIN user_account u ON u.login_id = 'seed.control'
WHERE n.title LIKE '[시드] %' AND n.audience IN ('ALL', 'CONTROL')
    AND n.notification_id%4 = 0 AND n.created_at < ctx.as_of - interval '4 seconds'
UNION ALL
SELECT n.notification_id, a.user_id, n.created_at + interval '6 seconds'
FROM notification n JOIN seed_facilities f USING (facility_id)
JOIN seed_hub_admins a ON a.seq = f.seq CROSS JOIN seed_context ctx
WHERE n.title LIKE '[시드] %' AND n.audience IN ('ALL', 'FACILITY')
    AND n.notification_id%3 = 0 AND n.created_at < ctx.as_of - interval '6 seconds';

DO $$
BEGIN
    IF (SELECT count(*) FROM seed_facilities) <> 36
        OR (SELECT count(*) FROM seed_drivers) <> 800
        OR (SELECT count(*) FROM seed_vehicles) <> 2400
        OR (SELECT count(*) FROM seed_entries) <> 18000
        OR (SELECT count(*) FROM seed_equipment) <> 72
    THEN
        RAISE EXCEPTION '생성한 핵심 시드 데이터의 건수가 예상과 다릅니다.';
    END IF;
END $$;

COMMIT;
