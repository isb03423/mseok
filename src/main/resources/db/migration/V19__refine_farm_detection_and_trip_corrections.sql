-- 실제 진입 전에 발급된 필증이 있는 과거 출입 건은 탐지에서 제외한다.
-- 출입 판정, 기존 검토 상태 및 조치 이력은 보존한다.
UPDATE vehicle_entry e SET violation_type = NULL, violation_detected_at = NULL
WHERE e.violation_type = 'NO_RECORD' AND EXISTS (
    SELECT 1 FROM disinfection d WHERE d.plate_no = e.plate_no AND d.completed_at <= e.entry_result_at
        AND d.certificate_no IS NOT NULL AND d.certificate_at <= e.entry_result_at);

-- 같은 탐지의 과거 알림은 마지막 알림만 노출하고, 나머지 알림과 읽음 이력은 보존한다.
UPDATE notification n SET audience = CASE WHEN e.violation_type IS NOT NULL AND n.notification_id = (
    SELECT max(previous.notification_id) FROM notification previous
    WHERE previous.category = 'VIOLATION' AND previous.target_type = 'VIOLATION' AND previous.target_id = e.entry_id
) THEN 'CONTROL' ELSE 'HIDDEN' END
FROM vehicle_entry e
WHERE n.category = 'VIOLATION' AND n.target_type = 'VIOLATION' AND n.target_id = e.entry_id;

UPDATE notification n SET audience = 'HIDDEN'
WHERE n.category = 'VIOLATION' AND n.target_type = 'VIOLATION'
    AND NOT EXISTS (SELECT 1 FROM vehicle_entry e WHERE e.entry_id = n.target_id);

-- 오인식으로 새 운행이 생성됐을 때 이전 운행의 자동 종료를 복원할 수 있도록 기록한다.
ALTER TABLE driver_travel_plan
    ADD COLUMN auto_closed_by_entry_id BIGINT REFERENCES vehicle_entry(entry_id),
    ADD COLUMN end_before_auto_close TIMESTAMPTZ;
