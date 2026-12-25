-- ============================================================================
-- V8: LabCare v2 Modules
-- 01 Multi-parameter result entry | 02 Subscription plans
-- 03 ABHA patient linking         | 04 Report themes & snapshotting
-- ============================================================================

-- ----------------------------------------------------------------------------
-- 01. Multi-parameter Result Entry & Optimistic Locking
-- ----------------------------------------------------------------------------
ALTER TABLE test_parameters
    ADD COLUMN IF NOT EXISTS code VARCHAR(60),
    ADD COLUMN IF NOT EXISTS parameter_type VARCHAR(20) NOT NULL DEFAULT 'NUMERIC',
    ADD COLUMN IF NOT EXISTS allowed_options JSONB,
    ADD COLUMN IF NOT EXISTS required BOOLEAN NOT NULL DEFAULT TRUE,
    ADD COLUMN IF NOT EXISTS formula TEXT;

UPDATE test_parameters
SET code = UPPER(REGEXP_REPLACE(BTRIM(name), '[^A-Za-z0-9]+', '_', 'g'))
WHERE code IS NULL;

ALTER TABLE test_orders
    ADD COLUMN IF NOT EXISTS result_revision INTEGER NOT NULL DEFAULT 1;

ALTER TABLE test_results
    ADD COLUMN IF NOT EXISTS version INTEGER NOT NULL DEFAULT 1,
    ADD COLUMN IF NOT EXISTS amended_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS amended_by UUID REFERENCES users(id),
    ADD COLUMN IF NOT EXISTS amendment_reason TEXT;

CREATE UNIQUE INDEX IF NOT EXISTS ux_test_results_tenant_order_item
    ON test_results(tenant_id, order_item_id);

ALTER TABLE result_parameters
    ADD COLUMN IF NOT EXISTS unit_snapshot VARCHAR(50),
    ADD COLUMN IF NOT EXISTS range_snapshot TEXT,
    ADD COLUMN IF NOT EXISTS updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP;

CREATE UNIQUE INDEX IF NOT EXISTS ux_result_parameters_result_param
    ON result_parameters(result_id, parameter_id);

CREATE TABLE IF NOT EXISTS result_revisions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id UUID NOT NULL REFERENCES tenants(id),
    order_id UUID NOT NULL REFERENCES test_orders(id) ON DELETE CASCADE,
    result_id UUID REFERENCES test_results(id) ON DELETE CASCADE,
    revision_number INTEGER NOT NULL,
    action VARCHAR(40) NOT NULL,
    reason TEXT,
    snapshot JSONB NOT NULL DEFAULT '{}',
    actor_id UUID REFERENCES users(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_result_revisions_tenant_order
    ON result_revisions(tenant_id, order_id, created_at DESC);

-- ----------------------------------------------------------------------------
-- 02. Subscription Plans (Paise pricing, Idempotency & Offline Licensing)
-- ----------------------------------------------------------------------------
ALTER TABLE subscription_plans
    ADD COLUMN IF NOT EXISTS price_paise BIGINT,
    ADD COLUMN IF NOT EXISTS duration_months INTEGER,
    ADD COLUMN IF NOT EXISTS description TEXT,
    ADD COLUMN IF NOT EXISTS sort_order INTEGER NOT NULL DEFAULT 0;

INSERT INTO subscription_plans (name, code, monthly_price, annual_price, price_paise, duration_months, description, sort_order, limits_json, active)
VALUES
    ('Yearly', 'YEARLY', 2999.00, 2999.00, 299900, 12, '12 months', 1, '{"durationLabel":"12 months","billingModel":"CALENDAR_YEARS"}'::jsonb, TRUE),
    ('Three Years', 'THREE_YEAR', 4999.00, 4999.00, 499900, 36, '36 months', 2, '{"durationLabel":"36 months","billingModel":"CALENDAR_YEARS"}'::jsonb, TRUE),
    ('Lifetime', 'LIFETIME', 9999.00, 9999.00, 999900, NULL, 'No fixed expiry', 3, '{"durationLabel":"No fixed expiry","billingModel":"LIFETIME"}'::jsonb, TRUE)
ON CONFLICT (code) DO UPDATE SET
    name = EXCLUDED.name,
    monthly_price = EXCLUDED.monthly_price,
    annual_price = EXCLUDED.annual_price,
    price_paise = EXCLUDED.price_paise,
    duration_months = EXCLUDED.duration_months,
    description = EXCLUDED.description,
    sort_order = EXCLUDED.sort_order,
    limits_json = EXCLUDED.limits_json,
    active = TRUE;

ALTER TABLE subscriptions
    ADD COLUMN IF NOT EXISTS plan_code VARCHAR(50),
    ADD COLUMN IF NOT EXISTS activated_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS entitlement_status VARCHAR(40) NOT NULL DEFAULT 'ACTIVE',
    ADD COLUMN IF NOT EXISTS updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP;

ALTER TABLE subscription_transactions
    ADD COLUMN IF NOT EXISTS amount_paise BIGINT,
    ADD COLUMN IF NOT EXISTS provider_order_id VARCHAR(200),
    ADD COLUMN IF NOT EXISTS idempotency_key VARCHAR(200),
    ADD COLUMN IF NOT EXISTS verified_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS metadata JSONB NOT NULL DEFAULT '{}';

CREATE UNIQUE INDEX IF NOT EXISTS ux_subscription_tx_idempotency
    ON subscription_transactions(idempotency_key)
    WHERE idempotency_key IS NOT NULL;

CREATE TABLE IF NOT EXISTS license_entitlements (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id UUID NOT NULL REFERENCES tenants(id),
    plan_code VARCHAR(50) NOT NULL,
    license_key TEXT NOT NULL UNIQUE,
    installation_id VARCHAR(200),
    issued_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expires_at TIMESTAMPTZ,
    status VARCHAR(40) NOT NULL DEFAULT 'ACTIVE',
    signature VARCHAR(256) NOT NULL,
    payload JSONB NOT NULL DEFAULT '{}',
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_license_entitlements_tenant
    ON license_entitlements(tenant_id, status);

-- ----------------------------------------------------------------------------
-- 03. ABHA Patient Linking (Masked Identifiers & Consent Audit Only)
-- ----------------------------------------------------------------------------
ALTER TABLE patients
    ADD COLUMN IF NOT EXISTS abha_address VARCHAR(120),
    ADD COLUMN IF NOT EXISTS abha_number_masked VARCHAR(32),
    ADD COLUMN IF NOT EXISTS abha_reference_hash VARCHAR(64),
    ADD COLUMN IF NOT EXISTS abha_link_status VARCHAR(30) NOT NULL DEFAULT 'NOT_LINKED',
    ADD COLUMN IF NOT EXISTS abha_consent_given BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS abha_consent_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS abha_linked_at TIMESTAMPTZ;

CREATE UNIQUE INDEX IF NOT EXISTS ux_patients_tenant_abha_hash
    ON patients(tenant_id, abha_reference_hash)
    WHERE abha_reference_hash IS NOT NULL AND deleted_at IS NULL;

CREATE TABLE IF NOT EXISTS patient_abha_events (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id UUID NOT NULL REFERENCES tenants(id),
    patient_id UUID NOT NULL REFERENCES patients(id) ON DELETE CASCADE,
    correlation_id VARCHAR(100) NOT NULL,
    event_type VARCHAR(50) NOT NULL,
    status VARCHAR(30) NOT NULL,
    mode VARCHAR(30) NOT NULL DEFAULT 'SANDBOX_STUB',
    details JSONB NOT NULL DEFAULT '{}',
    actor_id UUID REFERENCES users(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_patient_abha_events_tenant_patient
    ON patient_abha_events(tenant_id, patient_id, created_at DESC);

-- ----------------------------------------------------------------------------
-- 04. Report Theme Library & Template Snapshotting
-- ----------------------------------------------------------------------------
ALTER TABLE report_templates
    ADD COLUMN IF NOT EXISTS theme_key VARCHAR(60),
    ADD COLUMN IF NOT EXISTS base_theme_key VARCHAR(60),
    ADD COLUMN IF NOT EXISTS is_built_in BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE medical_reports
    ADD COLUMN IF NOT EXISTS template_id UUID REFERENCES report_templates(id),
    ADD COLUMN IF NOT EXISTS template_version INTEGER,
    ADD COLUMN IF NOT EXISTS template_snapshot JSONB;