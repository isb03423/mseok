
-- 현행 즉시 등록과 화면에서 제출한 소유 관계·동의를 보존한다.
-- 별도의 법정 등록신청서 심사 흐름에는 추가 입력 항목과 처리 API가 필요하다.
CREATE TABLE driver_vehicle_registration (
    vehicle_id BIGINT PRIMARY KEY REFERENCES vehicle(vehicle_id),
    applicant_id BIGINT NOT NULL REFERENCES user_account(user_id),
    ownership_type VARCHAR(20) NOT NULL CHECK (ownership_type IN ('SELF','COMPANY_OR_OTHER')),
    company_name VARCHAR(100),
    privacy_consent BOOLEAN NOT NULL CHECK (privacy_consent),
    consented_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX idx_driver_vehicle_registration_applicant ON driver_vehicle_registration(applicant_id);
