-- 시설과 발급일(KST)마다 6자리 필증 발급 순번을 관리한다.
CREATE TABLE certificate_issue_counter (
    facility_id BIGINT NOT NULL REFERENCES facility(facility_id),
    issue_date DATE NOT NULL,
    last_number INTEGER NOT NULL CHECK (last_number BETWEEN 1 AND 999999),
    PRIMARY KEY (facility_id, issue_date)
);

-- 시설 ID(최대 19자리), 발급일(8자리), 순번(6자리)을 구분자 없이 저장한다.
ALTER TABLE disinfection ALTER COLUMN certificate_no TYPE VARCHAR(33);
