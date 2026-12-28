-- 축산관계시설 관리자 계정·본인인증 요청을 추가하고, 도착 즉시 탐지와 승인 결정에 맞게 출입 제약을 넓힌다.
ALTER TABLE user_account DROP CONSTRAINT ck_user_account_role;
ALTER TABLE user_account ADD CONSTRAINT ck_user_account_role
    CHECK (role IN ('DRIVER', 'HUB_ADMIN', 'CONTROL_ADMIN', 'LIVESTOCK_ADMIN'));

-- 축산관계시설 관리자는 본인인증으로만 로그인하므로 아이디와 비밀번호가 없다.
ALTER TABLE user_account DROP CONSTRAINT ck_user_account_admin_credentials;
ALTER TABLE user_account ADD CONSTRAINT ck_user_account_admin_credentials CHECK (
    role IN ('DRIVER', 'LIVESTOCK_ADMIN') OR (login_id IS NOT NULL AND password_hash IS NOT NULL));

ALTER TABLE user_account ADD CONSTRAINT ck_user_account_livestock_profile
    CHECK (role <> 'LIVESTOCK_ADMIN' OR (facility_id IS NOT NULL AND phone IS NOT NULL));

CREATE UNIQUE INDEX uk_user_account_livestock_phone
    ON user_account (phone)
    WHERE role = 'LIVESTOCK_ADMIN';

CREATE TABLE livestock_identity_request (
    auth_request_id VARCHAR(36) PRIMARY KEY,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    expires_at TIMESTAMPTZ NOT NULL,
    verified_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_livestock_identity_status CHECK (status IN ('PENDING', 'VERIFIED', 'EXPIRED'))
);

ALTER TABLE vehicle_entry DROP CONSTRAINT vehicle_entry_violation_type_check;
ALTER TABLE vehicle_entry ADD CONSTRAINT vehicle_entry_violation_type_check
    CHECK (violation_type IN ('NO_RECORD', 'UNREGISTERED', 'NO_REDISINFECT_AFTER_RISK', 'RECOGNITION_FAIL'));

ALTER TABLE vehicle_entry DROP CONSTRAINT ck_entry_violation_detection;
ALTER TABLE vehicle_entry ADD CONSTRAINT ck_entry_violation_detection CHECK (
    (violation_type IS NULL AND violation_detected_at IS NULL)
    OR (violation_type IS NOT NULL AND violation_detected_at IS NOT NULL
        AND (plate_no IS NOT NULL OR violation_type = 'RECOGNITION_FAIL') AND review_status <> 'NONE'));

ALTER TABLE vehicle_entry DROP CONSTRAINT ck_entry_manual_decision;
ALTER TABLE vehicle_entry ADD CONSTRAINT ck_entry_manual_decision CHECK (
    (manual_decision IS NULL AND visit_purpose IS NULL AND manual_decision_reason IS NULL
        AND manual_decided_by IS NULL AND manual_decided_at IS NULL)
    OR (manual_decision IS NOT NULL AND (manual_decision = 'APPROVED' OR manual_decision_reason IS NOT NULL)
        AND manual_decided_by IS NOT NULL AND manual_decided_at IS NOT NULL));
