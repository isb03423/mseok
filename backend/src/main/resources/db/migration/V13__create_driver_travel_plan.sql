CREATE TABLE driver_travel_plan (
    plan_id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    vehicle_id BIGINT NOT NULL REFERENCES vehicle(vehicle_id),
    driver_id BIGINT NOT NULL REFERENCES user_account(user_id),
    route_from VARCHAR(100) NOT NULL,
    route_to VARCHAR(100) NOT NULL,
    started_at TIMESTAMPTZ NOT NULL,
    ended_at TIMESTAMPTZ,
    CHECK (ended_at IS NULL OR ended_at >= started_at)
);

CREATE UNIQUE INDEX uk_driver_travel_plan_active ON driver_travel_plan(vehicle_id) WHERE ended_at IS NULL;
CREATE INDEX idx_driver_travel_plan_vehicle_time ON driver_travel_plan(vehicle_id, started_at);

ALTER TABLE driver_identity_request DROP CONSTRAINT ck_driver_identity_service_type;
ALTER TABLE driver_identity_request ADD CONSTRAINT ck_driver_identity_service_type
    CHECK (service_type IS NULL OR service_type IN ('CERTIFICATE', 'VEHICLE_REGISTER', 'TRAVEL_PLAN'));
