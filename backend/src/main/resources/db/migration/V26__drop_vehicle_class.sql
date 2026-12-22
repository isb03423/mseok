-- 차종(vehicle_class) 항목을 사용하지 않도록 제거한다.
ALTER TABLE vehicle DROP COLUMN IF EXISTS vehicle_class;
