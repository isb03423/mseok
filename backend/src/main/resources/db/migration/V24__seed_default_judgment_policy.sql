-- 시드 스크립트를 실행하지 않은 환경에서도 출입 판정과 소독필증 발급이 동작하도록
-- 적용 중인 방역 판정 기준이 없을 때 초기 기본 기준을 등록한다.
ALTER TABLE judgment_policy
    ALTER COLUMN created_by DROP NOT NULL;

INSERT INTO judgment_policy (
    disinfect_valid_hours,
    redisinfect_window_hours,
    min_detection_confidence,
    min_ocr_confidence,
    duplicate_window_sec,
    effective_from,
    created_by
)
SELECT 24,
       72,
       0.5000,
       0.8000,
       10,
       COALESCE((SELECT max(effective_to) FROM judgment_policy), TIMESTAMPTZ '2020-01-01 00:00:00+09'),
       (SELECT user_id
        FROM user_account
        WHERE role = 'CONTROL_ADMIN'
        ORDER BY user_id
        LIMIT 1)
WHERE NOT EXISTS (
    SELECT 1 FROM judgment_policy WHERE effective_to IS NULL
);
