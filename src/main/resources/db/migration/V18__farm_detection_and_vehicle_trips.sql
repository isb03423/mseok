-- 출입 판정은 보존하고 실제 농가 진입에 대한 탐지 사유와 시각을 별도로 저장한다.
ALTER TABLE vehicle_entry
    ADD COLUMN violation_type VARCHAR(40) CHECK (violation_type IN ('NO_RECORD', 'UNREGISTERED')),
    ADD COLUMN violation_detected_at TIMESTAMPTZ,
    ADD COLUMN manual_decision VARCHAR(10) CHECK (manual_decision IN ('APPROVED', 'REJECTED')),
    ADD COLUMN visit_purpose VARCHAR(255),
    ADD COLUMN manual_decision_reason VARCHAR(255),
    ADD COLUMN manual_decided_by BIGINT REFERENCES user_account(user_id),
    ADD COLUMN manual_decided_at TIMESTAMPTZ,
    ADD CONSTRAINT ck_entry_violation_detection CHECK (
        (violation_type IS NULL AND violation_detected_at IS NULL)
        OR (violation_type IS NOT NULL AND violation_detected_at IS NOT NULL
            AND entry_result = 'ENTERED' AND plate_no IS NOT NULL AND review_status <> 'NONE')),
    ADD CONSTRAINT ck_entry_manual_decision CHECK (
        (manual_decision IS NULL AND visit_purpose IS NULL AND manual_decision_reason IS NULL
            AND manual_decided_by IS NULL AND manual_decided_at IS NULL)
        OR (manual_decision IS NOT NULL AND visit_purpose IS NOT NULL AND manual_decision_reason IS NOT NULL
            AND manual_decided_by IS NOT NULL AND manual_decided_at IS NOT NULL));

UPDATE vehicle_entry e
SET violation_type = e.judgment_reason, violation_detected_at = e.entry_result_at
FROM facility f
WHERE f.facility_id = e.facility_id AND f.facility_type = 'LIVESTOCK_FACILITY'
    AND f.facility_subtype = 'FARM' AND e.entry_result = 'ENTERED' AND e.entry_result_at IS NOT NULL
    AND e.plate_no IS NOT NULL AND e.judgment_reason IN ('NO_RECORD', 'UNREGISTERED') AND e.review_status <> 'NONE';

CREATE INDEX idx_entry_violation_detection ON vehicle_entry(facility_id, violation_detected_at DESC)
    WHERE violation_type IS NOT NULL;

-- 과거 알림 및 읽음 기록을 보존하면서 현재 정책에 해당하는 알림만 노출한다.
UPDATE notification n SET audience = CASE WHEN e.violation_type IS NOT NULL THEN 'CONTROL' ELSE 'HIDDEN' END
FROM vehicle_entry e
WHERE n.category = 'VIOLATION' AND n.target_type = 'VIOLATION' AND n.target_id = e.entry_id;

ALTER TABLE driver_travel_plan
    ALTER COLUMN route_from DROP NOT NULL,
    ALTER COLUMN route_to DROP NOT NULL,
    ADD COLUMN departure_entry_id BIGINT UNIQUE REFERENCES vehicle_entry(entry_id),
    ADD COLUMN arrival_entry_id BIGINT UNIQUE REFERENCES vehicle_entry(entry_id),
    ADD COLUMN auto_started BOOLEAN NOT NULL DEFAULT FALSE;

-- 이전 GPS 데이터와 기존 합성 경로는 그대로 조회하고 신규 장비 수신 기록은 운행 구간으로 연결한다.
ALTER TABLE gps_track ADD COLUMN trip_scoped BOOLEAN NOT NULL DEFAULT FALSE;
