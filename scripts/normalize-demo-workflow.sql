-- 시연용 차종·지역·필증·방역 판정 및 당일 거점 처리량을 정합성 있게 구성한다.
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

-- 실제 공공시설에 합성 필증이 발급된 경우 담당 관리자도 같은 시설에 연결한다.
WITH unmanned AS (
    SELECT DISTINCT f.facility_id,f.facility_name FROM disinfection d JOIN facility f USING(facility_id)
    WHERE d.completion_key LIKE 'demo-cert-%' AND f.mafra_key IS NOT NULL
        AND NOT EXISTS (SELECT 1 FROM user_account u WHERE u.facility_id=f.facility_id AND u.role='HUB_ADMIN')
), numbered AS (
    SELECT f.*,row_number() OVER (ORDER BY facility_id)+(SELECT count(*) FROM user_account WHERE role='HUB_ADMIN') AS n
    FROM unmanned f
)
INSERT INTO user_account (login_id,password_hash,user_name,role,facility_id,organization_name,phone,created_at)
SELECT 'seed.hub'||lpad(n::text,2,'0'),control.password_hash,'거점관리자 '||n,'HUB_ADMIN',f.facility_id,f.facility_name,
       '010000091'||lpad(n::text,2,'0'),now()-interval '900 days'
FROM numbered f CROSS JOIN user_account control WHERE control.login_id='seed.control';

UPDATE disinfection d SET confirmed_by = (
    SELECT min(u.user_id) FROM user_account u WHERE u.facility_id=d.facility_id AND u.role='HUB_ADMIN'
) WHERE d.completion_key LIKE 'demo-cert-%' AND confirmed_by IS NULL;

-- 가상 미등록 번호판도 일반 번호판의 문자 형식을 사용하고 인식·출입 기록을 함께 바꾼다.
UPDATE plate_recognition r SET recognized_plate='98하'||(6000+substring(r.event_key,'^demo-exception-([0-9]+)$')::int)::text
WHERE r.event_key ~ '^demo-exception-[0-9]+$' AND r.recognized_plate LIKE '가상미등록%';
UPDATE vehicle_entry e SET plate_no=r.recognized_plate FROM plate_recognition r
WHERE e.recognition_id=r.recognition_id AND r.event_key LIKE 'demo-exception-%' AND e.plate_no LIKE '가상미등록%';

-- 운행 번호와 차종·지역 코드 사이의 나머지 연산 상관관계를 제거한다.
CREATE TEMP TABLE workflow_trips ON COMMIT DROP AS
WITH journeys AS (
    SELECT p.plan_id,p.vehicle_id,p.started_at,p.ended_at,p.departure_entry_id,p.arrival_entry_id,
        right(v.registration_no,4)::int AS vehicle_no, (right(v.registration_no,4)::int-1)%17+1 AS region_no,
        substring(r.event_key,'^demo-trip-([0-9]+)-departure$')::int AS journey_no, dep.facility_id AS origin_id,
        dep.judgment_reason,dep.disinfection_id,dep.policy_id,origin.latitude AS origin_lat,origin.longitude AS origin_lon,
        dest.latitude AS destination_lat,dest.longitude AS destination_lon
    FROM driver_travel_plan p JOIN vehicle v USING(vehicle_id)
    JOIN vehicle_entry dep ON dep.entry_id=p.departure_entry_id
    JOIN plate_recognition r ON r.recognition_id=dep.recognition_id
    JOIN facility origin ON origin.facility_id=dep.facility_id
    LEFT JOIN vehicle_entry arr ON arr.entry_id=p.arrival_entry_id
    LEFT JOIN facility dest ON dest.facility_id=arr.facility_id
    WHERE r.event_key ~ '^demo-trip-[0-9]+-departure$' AND v.registration_no ~ '^DEMO-REG-[0-9]{4}$'
), ranked AS (
    SELECT j.*, row_number() OVER (PARTITION BY region_no,(disinfection_id IS NULL)
        ORDER BY md5('demo-certificate-'||journey_no),journey_no) AS state_rank
    FROM journeys j
)
SELECT r.*, CASE WHEN disinfection_id IS NULL THEN 'NO_RECORD'
                 WHEN state_rank <= 20+(region_no<=10)::int THEN 'EXPIRED' ELSE 'DISINFECT_OK' END AS desired_reason
FROM ranked r;
CREATE UNIQUE INDEX ON workflow_trips(journey_no);

-- 시연용 관리자 1인당 오늘 처리한 차량이 보이도록 기존 일반 운행의 시각만 재배치한다.
CREATE TEMP TABLE workflow_shifts ON COMMIT DROP AS
WITH today_counts AS (
    SELECT u.facility_id,u.login_id,count(e.entry_id) FILTER(WHERE e.attempted_at::date=current_date) AS today_count,
        CASE WHEN u.login_id='seed.hub01' THEN 18 ELSE 8+u.facility_id%4 END AS target_count
    FROM user_account u LEFT JOIN vehicle_entry e ON e.facility_id=u.facility_id
    WHERE u.role='HUB_ADMIN' AND u.login_id ~ '^seed.hub[0-9]+$'
    GROUP BY u.facility_id,u.login_id
), candidates AS (
    SELECT t.*,tc.target_count-tc.today_count AS needed,
        row_number() OVER (PARTITION BY t.vehicle_id ORDER BY
            CASE WHEN t.desired_reason<>'DISINFECT_OK' THEN 0 ELSE 1 END,md5('demo-today-'||t.journey_no)) AS vehicle_rank
    FROM workflow_trips t JOIN today_counts tc ON tc.facility_id=t.origin_id
    WHERE tc.today_count<tc.target_count AND t.journey_no<=6000 AND t.ended_at<current_date
        AND now()-current_date::timestamptz>interval '50 minutes'
        AND t.ended_at-t.started_at<=interval '38 minutes'
        AND 111.2*sqrt(power(t.destination_lat-t.origin_lat,2)+power((t.destination_lon-t.origin_lon)*cos(radians(t.origin_lat)),2))
            <= extract(epoch FROM t.ended_at-t.started_at)/60*0.9
        AND NOT EXISTS (SELECT 1 FROM gps_track g WHERE g.vehicle_id=t.vehicle_id)
        AND NOT EXISTS (SELECT 1 FROM driver_travel_plan p WHERE p.vehicle_id=t.vehicle_id AND (p.ended_at IS NULL OR p.ended_at>=current_date))
), ranked AS (
    SELECT c.*,row_number() OVER (PARTITION BY origin_id ORDER BY
        CASE WHEN desired_reason<>'DISINFECT_OK' THEN 0 ELSE 1 END,md5('demo-today-hub-'||journey_no)) AS hub_rank
    FROM candidates c WHERE vehicle_rank=1
), timing AS (
    SELECT r.*,current_date::timestamptz+interval '8 minutes'
        +(now()-current_date::timestamptz-interval '9 minutes'-(ended_at-started_at))*(journey_no*37%100)/100 AS new_start
    FROM ranked r WHERE hub_rank<=needed
)
SELECT t.journey_no,t.plan_id,t.vehicle_id,t.new_start-t.started_at AS delta
FROM timing t;
CREATE UNIQUE INDEX ON workflow_shifts(journey_no);

CREATE TEMP TABLE workflow_certificates ON COMMIT DROP AS
WITH times AS (
    SELECT d.disinfection_id,d.facility_id,d.completed_at AS old_completed,d.certificate_at AS old_certificate,
        d.entry_id AS old_entry,t.departure_entry_id,t.judgment_reason,t.desired_reason,p.disinfect_valid_hours,
        t.started_at+coalesce(s.delta,interval '0')-CASE WHEN t.desired_reason='EXPIRED' THEN
            (p.disinfect_valid_hours+6)*interval '1 hour' ELSE interval '5 minutes' END AS new_completed
    FROM workflow_trips t JOIN disinfection d ON d.disinfection_id=t.disinfection_id
    JOIN judgment_policy p USING(policy_id) LEFT JOIN workflow_shifts s USING(journey_no)
)
SELECT t.*,new_completed+interval '30 seconds' AS new_certificate,
       (new_completed+interval '30 seconds')::date AS issue_date,old_certificate::date AS old_date,
       CASE WHEN desired_reason='DISINFECT_OK' THEN departure_entry_id END AS new_entry
FROM times t WHERE t.new_completed<>t.old_completed OR t.judgment_reason<>t.desired_reason
    OR t.old_entry IS DISTINCT FROM CASE WHEN t.desired_reason='DISINFECT_OK' THEN t.departure_entry_id END;

CREATE TEMP TABLE workflow_numbers ON COMMIT DROP AS
SELECT t.disinfection_id,t.facility_id,t.issue_date,coalesce(c.last_number,0)+row_number() OVER (
    PARTITION BY t.facility_id,t.issue_date ORDER BY t.disinfection_id) AS daily_no
FROM workflow_certificates t LEFT JOIN certificate_issue_counter c USING(facility_id,issue_date)
WHERE t.issue_date<>t.old_date;

UPDATE disinfection d SET entry_id=t.new_entry,started_at=t.new_completed-interval '4 minutes',
    completed_at=t.new_completed,valid_until=t.new_completed+t.disinfect_valid_hours*interval '1 hour',
    certificate_at=t.new_certificate,created_at=t.new_completed,
    certificate_no=coalesce(n.facility_id::text||to_char(n.issue_date,'YYYYMMDD')||lpad(n.daily_no::text,6,'0'),d.certificate_no)
FROM workflow_certificates t LEFT JOIN workflow_numbers n USING(disinfection_id) WHERE d.disinfection_id=t.disinfection_id;

INSERT INTO certificate_issue_counter(facility_id,issue_date,last_number)
SELECT facility_id,issue_date,max(daily_no)::int FROM workflow_numbers GROUP BY 1,2
ON CONFLICT(facility_id,issue_date) DO UPDATE SET last_number=greatest(certificate_issue_counter.last_number,EXCLUDED.last_number);

UPDATE certificate_reprint r SET printed_at=least(r.printed_at+(t.new_certificate-t.old_certificate),now())
FROM workflow_certificates t WHERE r.disinfection_id=t.disinfection_id;

CREATE TEMP TABLE workflow_entries ON COMMIT DROP AS
SELECT e.entry_id,e.recognition_id,t.judgment_reason,t.desired_reason,f.facility_type,
       coalesce(s.delta,interval '0') AS delta
FROM workflow_trips t JOIN plate_recognition r
    ON substring(r.event_key,'^demo-trip-([0-9]+)-(?:departure|checkpoint|arrival)$')=t.journey_no::text
JOIN vehicle_entry e USING(recognition_id) JOIN facility f ON f.facility_id=e.facility_id
LEFT JOIN workflow_shifts s USING(journey_no)
WHERE t.judgment_reason<>t.desired_reason OR s.journey_no IS NOT NULL OR e.gate_command IS DISTINCT FROM
    CASE WHEN f.facility_type='DISINFECTION_HUB' OR t.desired_reason='DISINFECT_OK' THEN 'OPEN' ELSE 'HOLD' END;
CREATE UNIQUE INDEX ON workflow_entries(entry_id);

UPDATE plate_recognition r SET recognized_at=r.recognized_at+k.delta,corrected_at=r.corrected_at+k.delta
FROM workflow_entries k WHERE r.recognition_id=k.recognition_id AND k.delta<>interval '0';

UPDATE vehicle_entry e SET judgment=CASE WHEN k.desired_reason='DISINFECT_OK' THEN 'FULFILLED' ELSE 'UNFULFILLED' END,
    judgment_reason=k.desired_reason,attempted_at=e.attempted_at+k.delta,judged_at=e.judged_at+k.delta,
    entry_result_at=e.entry_result_at+k.delta,reviewed_at=e.reviewed_at+k.delta,
    violation_detected_at=e.violation_detected_at+k.delta,manual_decided_at=e.manual_decided_at+k.delta,
    gate_command=CASE WHEN k.facility_type='DISINFECTION_HUB' OR k.desired_reason='DISINFECT_OK' THEN 'OPEN' ELSE 'HOLD' END
FROM workflow_entries k WHERE e.entry_id=k.entry_id;

UPDATE violation_action a SET acted_at=a.acted_at+k.delta
FROM workflow_entries k WHERE a.entry_id=k.entry_id AND k.delta<>interval '0';
UPDATE notification n SET created_at=n.created_at+k.delta FROM workflow_entries k
WHERE n.target_type='VIOLATION' AND n.target_id=k.entry_id AND k.delta<>interval '0';
UPDATE notification_read r SET read_at=greatest(r.read_at,n.created_at) FROM notification n
WHERE r.notification_id=n.notification_id AND r.read_at<n.created_at;

-- 경로에 연결된 발급 시설이 변경된 시연 재출력은 해당 시설 담당 관리자에게 연결한다.
UPDATE certificate_reprint r SET actor_id=d.confirmed_by
FROM disinfection d,user_account u WHERE r.disinfection_id=d.disinfection_id AND u.user_id=r.actor_id
    AND d.completion_key LIKE 'demo-cert-%' AND r.reason='운전자 요청' AND u.role='HUB_ADMIN'
    AND u.facility_id<>d.facility_id AND d.confirmed_by IS NOT NULL
    AND NOT EXISTS (SELECT 1 FROM vehicle_entry e WHERE e.facility_id=u.facility_id AND e.disinfection_id=d.disinfection_id);

UPDATE driver_travel_plan p SET started_at=p.started_at+s.delta,ended_at=p.ended_at+s.delta
FROM workflow_shifts s WHERE p.plan_id=s.plan_id;

-- 최근 미확인 탐지 중 GPS 경로 조회가 가능한 차량도 알림에서 열어 볼 수 있게 연결한다.
-- 시연 알림 6건의 개수는 유지하며 기존 대상과 달라진 알림만 갱신한다.
CREATE TEMP TABLE workflow_alerts ON COMMIT DROP AS
WITH existing AS (
    SELECT notification_id,target_id,row_number() OVER (ORDER BY notification_id) AS seq FROM notification
    WHERE category='VIOLATION' AND audience='CONTROL'
        AND title IN ('미등록 차량 농장 진입 감지','소독필증 미확인 차량 감지')
        AND message LIKE '% 진입 차량의 방역 이력을 확인해 주세요.'
), candidates AS (
    SELECT e.entry_id,e.facility_id,e.violation_type,e.violation_detected_at,f.facility_name,
        row_number() OVER (ORDER BY EXISTS(SELECT 1 FROM gps_track g WHERE g.vehicle_id=e.vehicle_id) DESC,
            e.violation_detected_at DESC,e.entry_id DESC) AS seq
    FROM vehicle_entry e JOIN facility f ON f.facility_id=e.facility_id JOIN plate_recognition r USING(recognition_id)
    WHERE e.violation_type IS NOT NULL AND e.review_status IN ('PENDING','IN_PROGRESS')
        AND (r.event_key LIKE 'demo-trip-%' OR r.event_key LIKE 'demo-exception-%')
        AND e.violation_detected_at::date=current_date
)
SELECT n.notification_id,c.* FROM existing n JOIN candidates c USING(seq) WHERE n.target_id<>c.entry_id;

DELETE FROM notification_read r USING workflow_alerts a WHERE r.notification_id=a.notification_id;
UPDATE notification n SET facility_id=a.facility_id,target_id=a.entry_id,created_at=a.violation_detected_at,
    title=CASE WHEN a.violation_type='UNREGISTERED' THEN '미등록 차량 농장 진입 감지' ELSE '소독필증 미확인 차량 감지' END,
    message=a.facility_name||' 진입 차량의 방역 이력을 확인해 주세요.'
FROM workflow_alerts a WHERE n.notification_id=a.notification_id;

DO $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM vehicle_entry e JOIN disinfection d ON d.disinfection_id=e.disinfection_id
        JOIN plate_recognition r ON r.recognition_id=e.recognition_id WHERE r.event_key LIKE 'demo-trip-%'
        AND ((e.judgment_reason='DISINFECT_OK' AND (d.completed_at>e.attempted_at OR d.valid_until<e.attempted_at))
            OR (e.judgment_reason='EXPIRED' AND d.valid_until>=e.attempted_at))
    ) OR EXISTS (SELECT 1 FROM disinfection d JOIN vehicle_entry e ON e.entry_id=d.entry_id
        WHERE d.completion_key LIKE 'demo-cert-%' AND d.valid_until<e.attempted_at) THEN
        RAISE EXCEPTION '소독필증 유효기간과 방역 판정이 일치하지 않습니다.';
    END IF;
END $$;
COMMIT;
