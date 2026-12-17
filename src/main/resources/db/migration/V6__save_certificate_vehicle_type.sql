
ALTER TABLE disinfection ADD COLUMN vehicle_type VARCHAR(10)
    CHECK (vehicle_type ~ '^VT(0[1-9]|1[0-9])$');
