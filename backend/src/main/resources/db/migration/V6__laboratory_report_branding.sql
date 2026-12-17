ALTER TABLE tenant_settings
    ADD COLUMN IF NOT EXISTS report_header TEXT,
    ADD COLUMN IF NOT EXISTS report_signatory TEXT,
    ADD COLUMN IF NOT EXISTS report_logo_url TEXT;
