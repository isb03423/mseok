-- 인증/계정(AUTH-01~10) 및 기준 시설 테이블 추가.
-- DB 테이블 정의서 v3의 facility, user_account를 UserRole(DRIVER, HUB_ADMIN, CONTROL_ADMIN)에 맞춰 반영하고,
-- V1의 vehicle(owner_user_id, home_facility_id)에 외래키를 연결한다.

CREATE TABLE facility (
    facility_id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    facility_type VARCHAR(30) NOT NULL,
    facility_subtype VARCHAR(30),
    is_high_risk BOOLEAN NOT NULL DEFAULT FALSE,
    facility_name VARCHAR(100) NOT NULL,
    address VARCHAR(255),
    latitude NUMERIC(9, 6),
    longitude NUMERIC(9, 6),
    region VARCHAR(50),
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_facility_type CHECK (facility_type IN ('DISINFECTION_HUB', 'LIVESTOCK_FACILITY', 'CHECKPOINT')),
    CONSTRAINT ck_facility_subtype CHECK (
        facility_subtype IS NULL
        OR facility_subtype IN ('FARM', 'SLAUGHTERHOUSE', 'MANURE_PLANT', 'FEED_MILL')
    ),
    CONSTRAINT ck_facility_latitude CHECK (latitude IS NULL OR (latitude >= -90 AND latitude <= 90)),
    CONSTRAINT ck_facility_longitude CHECK (longitude IS NULL OR (longitude >= -180 AND longitude <= 180))
);

CREATE TABLE user_account (
    user_id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    login_id VARCHAR(50),
    password_hash VARCHAR(255),
    user_name VARCHAR(50) NOT NULL,
    role VARCHAR(30) NOT NULL,
    facility_id BIGINT,
    organization_name VARCHAR(100),
    phone VARCHAR(20),
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    last_login_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_user_account_login_id UNIQUE (login_id),
    CONSTRAINT fk_user_account_facility FOREIGN KEY (facility_id) REFERENCES facility (facility_id),
    CONSTRAINT ck_user_account_role CHECK (role IN ('DRIVER', 'HUB_ADMIN', 'CONTROL_ADMIN')),
    CONSTRAINT ck_user_account_admin_credentials CHECK (
        role = 'DRIVER' OR (login_id IS NOT NULL AND password_hash IS NOT NULL)
    ),
    CONSTRAINT ck_user_account_hub_facility CHECK (role <> 'HUB_ADMIN' OR facility_id IS NOT NULL)
);

CREATE INDEX idx_user_account_facility_id ON user_account (facility_id);
CREATE INDEX idx_user_account_phone ON user_account (phone);
CREATE UNIQUE INDEX uk_user_account_driver_phone
    ON user_account (phone)
    WHERE role = 'DRIVER' AND phone IS NOT NULL;

CREATE TABLE refresh_token (
    token_id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id BIGINT NOT NULL,
    token_hash VARCHAR(64) NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    revoked_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_refresh_token_hash UNIQUE (token_hash),
    CONSTRAINT fk_refresh_token_user FOREIGN KEY (user_id) REFERENCES user_account (user_id)
);

CREATE INDEX idx_refresh_token_user_id ON refresh_token (user_id);

CREATE TABLE sms_verification (
    verification_id VARCHAR(36) PRIMARY KEY,
    purpose VARCHAR(30) NOT NULL,
    phone VARCHAR(20) NOT NULL,
    code_hash VARCHAR(64) NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    verified_at TIMESTAMPTZ,
    attempt_count INT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_sms_verification_purpose CHECK (purpose IN ('FIND_ID', 'RESET_PASSWORD')),
    CONSTRAINT ck_sms_verification_attempt_count CHECK (attempt_count >= 0)
);

CREATE INDEX idx_sms_verification_phone_created ON sms_verification (phone, created_at DESC);

CREATE TABLE password_reset_token (
    token_id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id BIGINT NOT NULL,
    token_hash VARCHAR(64) NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    used_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_password_reset_token_hash UNIQUE (token_hash),
    CONSTRAINT fk_password_reset_token_user FOREIGN KEY (user_id) REFERENCES user_account (user_id)
);

CREATE INDEX idx_password_reset_token_user_id ON password_reset_token (user_id);

CREATE TABLE driver_pass_request (
    auth_request_id VARCHAR(36) PRIMARY KEY,
    service_type VARCHAR(30),
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    expires_at TIMESTAMPTZ NOT NULL,
    verified_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_driver_pass_service_type CHECK (
        service_type IS NULL OR service_type IN ('CERTIFICATE', 'VEHICLE_REGISTER')
    ),
    CONSTRAINT ck_driver_pass_status CHECK (status IN ('PENDING', 'VERIFIED', 'EXPIRED'))
);

ALTER TABLE vehicle
    ADD CONSTRAINT fk_vehicle_owner_user FOREIGN KEY (owner_user_id) REFERENCES user_account (user_id),
    ADD CONSTRAINT fk_vehicle_home_facility FOREIGN KEY (home_facility_id) REFERENCES facility (facility_id);

CREATE INDEX idx_vehicle_home_facility_id ON vehicle (home_facility_id);
