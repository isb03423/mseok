-- 실제 공공시설 목록은 독립 시연 DB의 시설 현황에 사용한다.
\set ON_ERROR_STOP on
\encoding UTF8
BEGIN;

DO $$
BEGIN
    IF current_database() <> 'mseok_demo' THEN
        RAISE EXCEPTION 'mseok_demo DB에서만 실행할 수 있습니다.';
    END IF;
END $$;
SELECT pg_advisory_xact_lock(284520261224);

CREATE TEMP TABLE demo_public_facilities (
    facility_type varchar(30), facility_name varchar(100), address varchar(255), region varchar(50),
    latitude numeric(9,6), longitude numeric(9,6), operating_hours text, public_contact_phone text,
    mafra_key text NOT NULL, mafra_synced_at timestamptz, PRIMARY KEY (facility_type, mafra_key)
) ON COMMIT DROP;
\copy demo_public_facilities FROM '/tmp/mafra-facilities.csv' CSV HEADER

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM demo_public_facilities WHERE facility_type = 'DISINFECTION_HUB')
        OR NOT EXISTS (SELECT 1 FROM demo_public_facilities WHERE facility_type = 'CHECKPOINT')
        OR EXISTS (SELECT 1 FROM demo_public_facilities WHERE facility_type NOT IN ('DISINFECTION_HUB','CHECKPOINT')) THEN
        RAISE EXCEPTION '거점 및 통제초소의 공공데이터 전체 목록이 필요합니다.';
    END IF;
END $$;

INSERT INTO facility (facility_type, facility_name, address, region, latitude, longitude, operating_hours,
                      public_contact_phone, mafra_key, mafra_synced_at)
SELECT facility_type, facility_name, address, region, latitude, longitude, operating_hours,
       public_contact_phone, mafra_key, mafra_synced_at FROM demo_public_facilities
ON CONFLICT (facility_type, mafra_key) DO UPDATE SET facility_name = EXCLUDED.facility_name,
    address = EXCLUDED.address, region = EXCLUDED.region, latitude = EXCLUDED.latitude,
    longitude = EXCLUDED.longitude, operating_hours = EXCLUDED.operating_hours,
    public_contact_phone = EXCLUDED.public_contact_phone, mafra_synced_at = EXCLUDED.mafra_synced_at,
    catalog_visible = TRUE, updated_at = now();

-- 합성 이력과 거점 계정의 참조는 유지하고 실제 공공시설만 시설 현황에 표시한다.
UPDATE facility SET catalog_visible = FALSE, updated_at = now()
WHERE facility_type IN ('DISINFECTION_HUB','CHECKPOINT') AND mafra_key IS NULL
    AND address LIKE '% (시연용 시설)' AND catalog_visible;

COMMIT;
