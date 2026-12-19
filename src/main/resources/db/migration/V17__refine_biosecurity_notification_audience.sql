-- 기존 알림 중 타 위험 시설 방문에 해당하지 않는 재소독 미이행 알림을 숨긴다.
UPDATE notification n
SET audience = 'HIDDEN'
FROM vehicle_entry e JOIN facility f ON f.facility_id = e.facility_id
WHERE n.target_type = 'VIOLATION' AND n.target_id = e.entry_id
    AND n.category = 'VIOLATION'
    AND n.title IN ('방역 이행 확인 요청', '[시드] 방역 이행 확인 요청')
    AND n.audience = 'CONTROL'
    AND f.facility_type IN ('CHECKPOINT', 'LIVESTOCK_FACILITY')
    AND e.judgment_reason = 'NO_REDISINFECT_AFTER_RISK'
    AND NOT EXISTS (
        SELECT 1 FROM vehicle_entry risk JOIN facility origin ON origin.facility_id = risk.facility_id
        WHERE risk.entry_id = e.risk_entry_id AND risk.facility_id <> e.facility_id
            AND origin.facility_type IN ('CHECKPOINT', 'LIVESTOCK_FACILITY')
    );
