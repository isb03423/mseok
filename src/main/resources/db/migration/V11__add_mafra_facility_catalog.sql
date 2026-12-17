ALTER TABLE facility
    ADD COLUMN mafra_key TEXT,
    ADD COLUMN mafra_synced_at TIMESTAMPTZ,
    ADD COLUMN operating_hours TEXT,
    ADD COLUMN public_contact_phone TEXT,
    ADD COLUMN catalog_visible BOOLEAN NOT NULL DEFAULT TRUE,
    ADD CONSTRAINT uq_facility_mafra_key UNIQUE (facility_type, mafra_key);
