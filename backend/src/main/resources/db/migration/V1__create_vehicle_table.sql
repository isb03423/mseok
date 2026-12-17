-- DB 테이블 정의서 (1단계 초안, v3)의 vehicle 테이블 구조에
-- API-01/02(운전자 본인 차량 조회·등록)용 owner_user_id를 추가한 1차 스키마.
-- 추후 user_account, facility 테이블 추가 시 owner_user_id, home_facility_id에 FK를 연결한다.

CREATE TABLE vehicle (
    vehicle_id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    owner_user_id BIGINT NOT NULL,
    plate_no VARCHAR(20) NOT NULL,
    vehicle_type VARCHAR(10) NOT NULL,
    registration_no VARCHAR(30),
    home_facility_id BIGINT,
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    registered_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    memo VARCHAR(255),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_vehicle_plate_no UNIQUE (plate_no),
    CONSTRAINT uk_vehicle_registration_no UNIQUE (registration_no),
    CONSTRAINT ck_vehicle_type CHECK (vehicle_type IN (
        'VT01', 'VT02', 'VT03', 'VT04', 'VT05',
        'VT06', 'VT07', 'VT08', 'VT09', 'VT10',
        'VT11', 'VT12', 'VT13', 'VT14', 'VT15',
        'VT16', 'VT17', 'VT18', 'VT19'
    )),
    CONSTRAINT ck_vehicle_status CHECK (status IN ('ACTIVE', 'SUSPENDED', 'CANCELLED'))
);

CREATE INDEX idx_vehicle_owner_user_id ON vehicle (owner_user_id);
