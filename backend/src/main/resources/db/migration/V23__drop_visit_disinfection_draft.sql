-- 소독 완료 전 방문 초안(visit_disinfection_draft)을 제거하고
-- 방문-발급 필증 연결(entry_id)과 멱등성 키(completion_key)를 disinfection으로 이관한다.
ALTER TABLE disinfection
    ADD COLUMN entry_id BIGINT UNIQUE REFERENCES vehicle_entry(entry_id),
    ADD COLUMN completion_key VARCHAR(100);

UPDATE disinfection d
SET entry_id = vdd.entry_id,
    completion_key = vdd.completion_key,
    driver_name = COALESCE(d.driver_name, vdd.driver_name),
    driver_phone = COALESCE(d.driver_phone, vdd.driver_phone),
    vehicle_type = COALESCE(d.vehicle_type, vdd.vehicle_type),
    route_from = COALESCE(d.route_from, vdd.route_from),
    route_to = COALESCE(d.route_to, vdd.route_to),
    disinfection_note = COALESCE(d.disinfection_note, vdd.disinfection_note)
FROM visit_disinfection_draft vdd
WHERE vdd.issued_disinfection_id = d.disinfection_id;

DROP TABLE visit_disinfection_draft;
