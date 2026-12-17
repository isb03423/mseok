
CREATE TABLE equipment (
    equipment_id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    facility_id BIGINT NOT NULL REFERENCES facility (facility_id),
    equipment_name VARCHAR(100) NOT NULL,
    installed_at DATE,
    operating_hours NUMERIC(12,2) CHECK (operating_hours >= 0),
    temperature_min_c NUMERIC(8,3),
    pressure_min_mpa NUMERIC(8,3) CHECK (pressure_min_mpa >= 0),
    chemical_min_pct NUMERIC(5,2) CHECK (chemical_min_pct BETWEEN 0 AND 100),
    flow_min_lpm NUMERIC(10,3) CHECK (flow_min_lpm >= 0)
);
CREATE INDEX idx_equipment_facility ON equipment(facility_id);

CREATE TABLE equipment_telemetry (
    telemetry_id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    equipment_id BIGINT NOT NULL REFERENCES equipment(equipment_id),
    measured_at TIMESTAMPTZ NOT NULL,
    temperature_c NUMERIC(8,3),
    pressure_mpa NUMERIC(8,3) CHECK (pressure_mpa >= 0),
    chemical_remain_pct NUMERIC(5,2) CHECK (chemical_remain_pct BETWEEN 0 AND 100),
    flow_rate_lpm NUMERIC(10,3) CHECK (flow_rate_lpm >= 0),
    operating_status VARCHAR(20) NOT NULL CHECK (operating_status IN ('NORMAL','WARNING','FAULT','STOPPED')),
    threshold_exceeded BOOLEAN NOT NULL,
    received_at TIMESTAMPTZ NOT NULL,
    UNIQUE (equipment_id, measured_at)
);

CREATE TABLE equipment_inspection_plan (
    plan_id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    equipment_id BIGINT NOT NULL REFERENCES equipment(equipment_id),
    scheduled_date DATE NOT NULL,
    assignee_name VARCHAR(50) NOT NULL,
    note VARCHAR(255),
    status VARCHAR(20) NOT NULL DEFAULT 'SCHEDULED',
    created_by BIGINT NOT NULL REFERENCES user_account(user_id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_inspection_plan_equipment_date ON equipment_inspection_plan(equipment_id, scheduled_date);

CREATE TABLE equipment_maintenance (
    maintenance_id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    equipment_id BIGINT NOT NULL REFERENCES equipment(equipment_id),
    performed_date DATE NOT NULL,
    work_description VARCHAR(255) NOT NULL,
    result VARCHAR(50) NOT NULL,
    created_by BIGINT NOT NULL REFERENCES user_account(user_id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_maintenance_equipment_date ON equipment_maintenance(equipment_id, performed_date DESC);
