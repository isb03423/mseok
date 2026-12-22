ALTER TABLE judgment_policy RENAME COLUMN min_confidence TO min_ocr_confidence;

ALTER TABLE judgment_policy
    ADD COLUMN min_detection_confidence NUMERIC(5, 4) NOT NULL DEFAULT 0.50
        CHECK (min_detection_confidence BETWEEN 0 AND 1);

-- 기존 인식 결과와 실제로 수집된 개별 신뢰도는 유지한다.
ALTER TABLE plate_recognition DROP COLUMN confidence;
