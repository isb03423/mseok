-- 미등록 차량 소독필증 발급 시 자유 입력 차량용도를 저장할 수 있도록 vehicle_type 제약을 완화한다.
ALTER TABLE disinfection DROP CONSTRAINT IF EXISTS disinfection_vehicle_type_check;
ALTER TABLE disinfection ALTER COLUMN vehicle_type TYPE VARCHAR(100);
