ALTER TABLE notification ADD COLUMN audience VARCHAR(16) NOT NULL DEFAULT 'ALL'
    CHECK (audience IN ('ALL', 'FACILITY', 'CONTROL', 'HIDDEN'));

-- 기존 방역 알림의 이력과 읽음 기록은 보존하면서 새 수신 정책을 적용한다.
UPDATE notification n
SET audience = CASE
    WHEN e.judgment_reason = 'UNREGISTERED' THEN 'FACILITY'
    WHEN f.facility_type IN ('CHECKPOINT', 'LIVESTOCK_FACILITY')
        AND e.judgment_reason IN ('NO_RECORD', 'EXPIRED', 'NO_REDISINFECT_AFTER_RISK') THEN 'CONTROL'
    ELSE 'HIDDEN'
END
FROM vehicle_entry e JOIN facility f ON f.facility_id = e.facility_id
WHERE n.target_type = 'VIOLATION' AND n.target_id = e.entry_id
    AND n.category = 'VIOLATION'
    AND n.title IN ('방역 이행 확인 요청', '[시드] 방역 이행 확인 요청');
