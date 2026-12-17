-- 운전자 본인인증 수단을 PASS 전용에서 KG이니시스 통합 간편인증(포트원 V2)으로 일반화한다.
-- 이미 적용된 V2의 체크섬을 유지하기 위해 별도 V3 마이그레이션으로 테이블·제약 이름을 변경한다.

ALTER TABLE driver_pass_request
    RENAME TO driver_identity_request;

ALTER TABLE driver_identity_request
    RENAME CONSTRAINT ck_driver_pass_service_type TO ck_driver_identity_service_type;

ALTER TABLE driver_identity_request
    RENAME CONSTRAINT ck_driver_pass_status TO ck_driver_identity_status;
