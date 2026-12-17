
ALTER TABLE vehicle_entry ADD COLUMN reported_gate_command VARCHAR(10)
    CHECK (reported_gate_command IN ('OPEN','HOLD'));
