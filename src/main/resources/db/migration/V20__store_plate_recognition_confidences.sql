ALTER TABLE plate_recognition
    ADD COLUMN detection_confidence NUMERIC(5, 4) CHECK (detection_confidence BETWEEN 0 AND 1),
    ADD COLUMN ocr_confidence NUMERIC(5, 4) CHECK (ocr_confidence BETWEEN 0 AND 1);
