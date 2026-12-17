
ALTER TABLE vehicle ADD COLUMN vehicle_class VARCHAR(30);
ALTER TABLE facility
    ADD COLUMN inspection_in_progress BOOLEAN NOT NULL DEFAULT false,
    ADD COLUMN last_inspected_date DATE;
ALTER TABLE gps_track
    ADD COLUMN position_address VARCHAR(255),
    ADD COLUMN route_type VARCHAR(30);

ALTER TABLE vehicle_entry ADD COLUMN route_type VARCHAR(30);
