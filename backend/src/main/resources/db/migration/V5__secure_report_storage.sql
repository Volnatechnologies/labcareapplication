ALTER TABLE medical_reports
    ADD COLUMN pdf_data BYTEA,
    ADD COLUMN amended_at TIMESTAMPTZ,
    ADD COLUMN amendment_reason TEXT,
    ADD COLUMN verification_code VARCHAR(64);

CREATE UNIQUE INDEX idx_medical_reports_verification_code
    ON medical_reports(verification_code)
    WHERE verification_code IS NOT NULL;
