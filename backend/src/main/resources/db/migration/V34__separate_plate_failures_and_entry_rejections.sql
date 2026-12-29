-- 시설의 인식 기록과 번호판 정정 이력은 보존하고 관리자 탐지 알림만 숨긴다.
UPDATE notification n SET audience = 'HIDDEN'
FROM vehicle_entry e
WHERE n.target_id = e.entry_id AND n.category = 'VIOLATION' AND n.target_type = 'VIOLATION'
    AND n.audience IN ('CONTROL', 'ALL') AND e.violation_type = 'RECOGNITION_FAIL';

-- 이미 진행한 검토와 조치 이력은 보존한다.
UPDATE vehicle_entry
SET violation_type = NULL, violation_detected_at = NULL,
    review_status = CASE WHEN review_status = 'PENDING' THEN 'NONE' ELSE review_status END
WHERE violation_type = 'RECOGNITION_FAIL';

ALTER TABLE vehicle_entry DROP CONSTRAINT vehicle_entry_violation_type_check;
ALTER TABLE vehicle_entry DROP CONSTRAINT ck_entry_violation_detection;
ALTER TABLE vehicle_entry ADD CONSTRAINT vehicle_entry_violation_type_check
    CHECK (violation_type IN ('NO_RECORD', 'UNREGISTERED', 'NO_REDISINFECT_AFTER_RISK', 'ENTRY_REJECTED'));
ALTER TABLE vehicle_entry ADD CONSTRAINT ck_entry_violation_detection CHECK (
    (violation_type IS NULL AND violation_detected_at IS NULL)
    OR (violation_type IS NOT NULL AND violation_detected_at IS NOT NULL
        AND plate_no IS NOT NULL AND review_status <> 'NONE'));

-- 거점의 수동 출입 거부와 구분해 축산관계시설에서 실제 거절된 건만 결정 시각으로 복원한다.
WITH rejected AS (
    UPDATE vehicle_entry e
    SET violation_type = 'ENTRY_REJECTED', violation_detected_at = e.manual_decided_at, review_status = 'PENDING'
    FROM facility f
    WHERE e.facility_id = f.facility_id AND f.facility_type = 'LIVESTOCK_FACILITY'
        AND e.manual_decision = 'REJECTED' AND e.manual_decided_at IS NOT NULL
        AND e.plate_no IS NOT NULL AND e.violation_type IS NULL AND e.review_status = 'NONE'
    RETURNING e.facility_id, e.entry_id, e.manual_decided_at
)
INSERT INTO notification (facility_id, category, severity, title, message, target_type, target_id, created_at, audience)
SELECT facility_id, 'VIOLATION', 'WARNING', '진입 거절 차량',
       '축산관계시설 관리자가 차량 진입을 거절했습니다. 탐지 내역을 확인해 주세요.',
       'VIOLATION', entry_id, manual_decided_at, 'CONTROL'
FROM rejected;
