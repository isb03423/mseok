ALTER TABLE vehicle_entry DROP CONSTRAINT vehicle_entry_check;
ALTER TABLE vehicle_entry ADD CONSTRAINT ck_entry_judgment_reason CHECK (
    (judgment = 'FULFILLED' AND judgment_reason IN ('DISINFECT_OK', 'REDISINFECT_OK'))
    OR (judgment = 'UNFULFILLED' AND judgment_reason IN ('NO_RECORD', 'EXPIRED', 'CERTIFICATE_USED'))
    OR (judgment = 'NEEDS_CHECK' AND judgment_reason IN (
        'UNREGISTERED', 'NO_REDISINFECT_AFTER_RISK', 'RECOGNITION_FAIL'))
);

-- 사용 처리가 도입되기 전에 받은 유효 알림도 현재 필증 상태를 반영한다.
UPDATE notification n
SET title = CASE WHEN e.manual_decision = 'APPROVED' THEN '진입 승인 · 소독필증 사용 완료'
                 ELSE '차량 도착 · 소독필증 사용 완료' END,
    severity = CASE WHEN e.manual_decision = 'APPROVED' THEN 'INFO' ELSE 'WARNING' END,
    message = CASE WHEN e.manual_decision = 'APPROVED' THEN '차량 진입이 승인되어 소독필증 사용이 완료되었습니다.'
                   ELSE '이미 사용한 소독필증으로는 진입할 수 없습니다.' END
FROM vehicle_entry e JOIN disinfection d ON d.disinfection_id = e.disinfection_id
WHERE n.target_id = e.entry_id AND n.target_type = 'VISIT' AND n.audience = 'FACILITY'
    AND n.title = '차량 도착 · 소독필증 유효' AND d.used_at IS NOT NULL;
