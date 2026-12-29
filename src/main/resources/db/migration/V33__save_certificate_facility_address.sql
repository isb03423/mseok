-- 기존 필증은 발급 당시 주소를 알 수 없으므로 원래 소독지역 표시를 유지한다.
ALTER TABLE disinfection ADD COLUMN facility_address VARCHAR(255);
