
CREATE TABLE judgment_policy (
    policy_id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    disinfect_valid_hours INTEGER NOT NULL CHECK (disinfect_valid_hours > 0),
    redisinfect_window_hours INTEGER NOT NULL CHECK (redisinfect_window_hours > 0),
    min_confidence NUMERIC(5,4) NOT NULL CHECK (min_confidence BETWEEN 0 AND 1),
    duplicate_window_sec INTEGER NOT NULL CHECK (duplicate_window_sec >= 0),
    effective_from TIMESTAMPTZ NOT NULL,
    effective_to TIMESTAMPTZ CHECK (effective_to > effective_from),
    created_by BIGINT NOT NULL REFERENCES user_account(user_id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX uq_judgment_policy_current ON judgment_policy ((1)) WHERE effective_to IS NULL;

CREATE TABLE plate_recognition (
    recognition_id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    duplicate_of_id BIGINT REFERENCES plate_recognition(recognition_id),
    facility_id BIGINT NOT NULL REFERENCES facility(facility_id),
    camera_code VARCHAR(30),
    recognized_at TIMESTAMPTZ NOT NULL,
    recognized_plate VARCHAR(20),
    confidence NUMERIC(5,4) CHECK (confidence BETWEEN 0 AND 1),
    result VARCHAR(20) NOT NULL CHECK (result IN ('SUCCESS','LOW_CONFIDENCE','FAIL')),
    image_path VARCHAR(255),
    corrected_plate VARCHAR(20),
    corrected_by BIGINT REFERENCES user_account(user_id),
    corrected_at TIMESTAMPTZ,
    event_key VARCHAR(100),
    UNIQUE (facility_id, event_key),
    CHECK (corrected_plate IS NULL OR (corrected_by IS NOT NULL AND corrected_at IS NOT NULL))
);
CREATE INDEX idx_recognition_facility_time ON plate_recognition(facility_id, recognized_at DESC);
CREATE INDEX idx_recognition_facility_plate ON plate_recognition(facility_id, recognized_plate, recognized_at DESC);

CREATE TABLE disinfection (
    disinfection_id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    vehicle_id BIGINT REFERENCES vehicle(vehicle_id),
    plate_no VARCHAR(20) NOT NULL,
    facility_id BIGINT NOT NULL REFERENCES facility(facility_id),
    started_at TIMESTAMPTZ,
    completed_at TIMESTAMPTZ NOT NULL,
    valid_until TIMESTAMPTZ NOT NULL CHECK (valid_until > completed_at),
    disinfection_note VARCHAR(255),
    certificate_no VARCHAR(30) UNIQUE,
    certificate_at TIMESTAMPTZ,
    driver_name VARCHAR(50),
    driver_phone VARCHAR(20),
    route_from VARCHAR(100),
    route_to VARCHAR(100),
    confirmed_by BIGINT REFERENCES user_account(user_id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (plate_no, facility_id, completed_at),
    CHECK ((certificate_no IS NULL) = (certificate_at IS NULL))
);
CREATE INDEX idx_disinfection_plate_time ON disinfection(plate_no, completed_at DESC);
CREATE INDEX idx_disinfection_vehicle_time ON disinfection(vehicle_id, completed_at DESC);
CREATE INDEX idx_disinfection_facility_time ON disinfection(facility_id, completed_at DESC);

CREATE TABLE vehicle_entry (
    entry_id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    recognition_id BIGINT NOT NULL UNIQUE REFERENCES plate_recognition(recognition_id),
    facility_id BIGINT NOT NULL REFERENCES facility(facility_id),
    vehicle_id BIGINT REFERENCES vehicle(vehicle_id),
    risk_entry_id BIGINT REFERENCES vehicle_entry(entry_id),
    plate_no VARCHAR(20),
    attempted_at TIMESTAMPTZ NOT NULL,
    entry_direction VARCHAR(10) NOT NULL DEFAULT 'IN' CHECK (entry_direction IN ('IN','OUT','PASS')),
    judgment VARCHAR(20) NOT NULL,
    judgment_reason VARCHAR(40) NOT NULL,
    disinfection_id BIGINT REFERENCES disinfection(disinfection_id),
    judged_at TIMESTAMPTZ NOT NULL,
    policy_id BIGINT NOT NULL REFERENCES judgment_policy(policy_id),
    gate_command VARCHAR(10) CHECK (gate_command IN ('OPEN','HOLD')),
    entry_result VARCHAR(20) NOT NULL DEFAULT 'WAITING'
        CHECK (entry_result IN ('WAITING','ENTERED','NOT_ENTERED','UNKNOWN')),
    entry_result_at TIMESTAMPTZ,
    review_status VARCHAR(20) NOT NULL CHECK (review_status IN ('NONE','PENDING','IN_PROGRESS','DONE')),
    reviewed_by BIGINT REFERENCES user_account(user_id),
    reviewed_at TIMESTAMPTZ,
    review_result VARCHAR(20) CHECK (review_result IN ('VIOLATION','FALSE_ALARM','OTHER')),
    review_note VARCHAR(255),
    CHECK (
        (judgment = 'FULFILLED' AND judgment_reason IN ('DISINFECT_OK','REDISINFECT_OK'))
        OR (judgment = 'UNFULFILLED' AND judgment_reason IN ('NO_RECORD','EXPIRED'))
        OR (judgment = 'NEEDS_CHECK' AND judgment_reason IN (
            'UNREGISTERED','NO_REDISINFECT_AFTER_RISK','RECOGNITION_FAIL'))
    ),
    CHECK (plate_no IS NOT NULL OR judgment_reason = 'RECOGNITION_FAIL'),
    CHECK (judgment_reason <> 'NO_REDISINFECT_AFTER_RISK' OR risk_entry_id IS NOT NULL),
    CHECK (review_status <> 'DONE' OR review_result IS NOT NULL)
);
CREATE INDEX idx_entry_facility_time ON vehicle_entry(facility_id, attempted_at DESC);
CREATE INDEX idx_entry_vehicle_time ON vehicle_entry(vehicle_id, attempted_at DESC);
CREATE INDEX idx_entry_plate_time ON vehicle_entry(plate_no, attempted_at DESC);
CREATE INDEX idx_entry_open_review ON vehicle_entry(facility_id, attempted_at) WHERE review_status IN ('PENDING','IN_PROGRESS');

-- 방문 입력의 초안과 판정에 사용한 소독 이력은 별도로 관리한다.
CREATE TABLE visit_disinfection_draft (
    entry_id BIGINT PRIMARY KEY REFERENCES vehicle_entry(entry_id),
    driver_name VARCHAR(50),
    driver_phone VARCHAR(20),
    vehicle_type VARCHAR(10),
    species_or_cargo VARCHAR(100),
    disinfected_at TIMESTAMPTZ,
    route_from VARCHAR(100),
    route_to VARCHAR(100),
    disinfection_note VARCHAR(255),
    disinfection_zone_type VARCHAR(50),
    region_name VARCHAR(50),
    issued_disinfection_id BIGINT UNIQUE REFERENCES disinfection(disinfection_id),
    completion_key VARCHAR(100)
);

CREATE TABLE certificate_reprint (
    reprint_id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    disinfection_id BIGINT NOT NULL REFERENCES disinfection(disinfection_id),
    reason VARCHAR(255),
    actor_id BIGINT NOT NULL REFERENCES user_account(user_id),
    printed_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX idx_reprint_disinfection ON certificate_reprint(disinfection_id);

CREATE TABLE gps_track (
    track_id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    vehicle_id BIGINT NOT NULL REFERENCES vehicle(vehicle_id),
    latitude NUMERIC(9,6) NOT NULL CHECK (latitude BETWEEN -90 AND 90),
    longitude NUMERIC(9,6) NOT NULL CHECK (longitude BETWEEN -180 AND 180),
    recorded_at TIMESTAMPTZ NOT NULL,
    received_at TIMESTAMPTZ NOT NULL,
    speed_kmh NUMERIC(6,2) CHECK (speed_kmh >= 0),
    source VARCHAR(10) NOT NULL CHECK (source IN ('MOCK','DEVICE'))
);
CREATE INDEX idx_gps_vehicle_time ON gps_track(vehicle_id, recorded_at DESC, track_id DESC);

CREATE TABLE violation_action (
    action_id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    entry_id BIGINT NOT NULL REFERENCES vehicle_entry(entry_id),
    acted_at TIMESTAMPTZ NOT NULL,
    actor_id BIGINT NOT NULL REFERENCES user_account(user_id),
    action_type VARCHAR(30) NOT NULL CHECK (action_type IN ('ISSUE_CERTIFICATE','REDISINFECT','RESTRICT_ENTRY','OTHER')),
    note VARCHAR(255),
    review_status VARCHAR(20) NOT NULL CHECK (review_status IN ('IN_PROGRESS','DONE')),
    review_result VARCHAR(20) CHECK (review_result IN ('VIOLATION','FALSE_ALARM','OTHER')),
    CHECK (review_status <> 'DONE' OR review_result IS NOT NULL)
);
CREATE INDEX idx_violation_action_entry ON violation_action(entry_id, acted_at DESC);

CREATE TABLE notification (
    notification_id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    facility_id BIGINT REFERENCES facility(facility_id),
    category VARCHAR(20) NOT NULL CHECK (category IN ('VIOLATION','FACILITY','GPS','EQUIPMENT','REPORT')),
    severity VARCHAR(20) NOT NULL CHECK (severity IN ('CRITICAL','WARNING','INFO')),
    title VARCHAR(120) NOT NULL,
    message VARCHAR(255) NOT NULL,
    target_type VARCHAR(30),
    target_id BIGINT,
    created_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX idx_notification_scope_time ON notification (facility_id, created_at DESC);
CREATE TABLE notification_read (
    notification_id BIGINT NOT NULL REFERENCES notification(notification_id),
    user_id BIGINT NOT NULL REFERENCES user_account(user_id),
    read_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (notification_id, user_id)
);
