-- 기존 방문 목적은 보존하고, 새 출입 판정은 출입 사유만으로 저장할 수 있게 한다.
ALTER TABLE vehicle_entry DROP CONSTRAINT ck_entry_manual_decision;

ALTER TABLE vehicle_entry ADD CONSTRAINT ck_entry_manual_decision CHECK (
    (manual_decision IS NULL AND visit_purpose IS NULL AND manual_decision_reason IS NULL
        AND manual_decided_by IS NULL AND manual_decided_at IS NULL)
    OR (manual_decision IS NOT NULL AND manual_decision_reason IS NOT NULL
        AND manual_decided_by IS NOT NULL AND manual_decided_at IS NOT NULL));
