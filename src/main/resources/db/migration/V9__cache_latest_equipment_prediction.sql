
CREATE TABLE equipment_prediction_snapshot (
    equipment_id BIGINT PRIMARY KEY REFERENCES equipment(equipment_id),
    telemetry_through TIMESTAMPTZ NOT NULL,
    predicted_status VARCHAR(30) NOT NULL CHECK (predicted_status IN ('NORMAL','WARNING','PREDICTED_FAILURE')),
    predicted_failure_date DATE,
    remaining_life_days NUMERIC(12,2) CHECK (remaining_life_days >= 0),
    risk_level VARCHAR(30),
    calculated_at TIMESTAMPTZ NOT NULL
);
