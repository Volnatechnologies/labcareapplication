CREATE TABLE IF NOT EXISTS report_templates (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id UUID NOT NULL REFERENCES tenants(id),
    name VARCHAR(200) NOT NULL,
    department VARCHAR(100),
    template_json JSONB NOT NULL DEFAULT '{}',
    version_number INTEGER NOT NULL DEFAULT 1,
    is_default BOOLEAN NOT NULL DEFAULT FALSE,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_by UUID REFERENCES users(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE UNIQUE INDEX IF NOT EXISTS ux_report_templates_tenant_name
    ON report_templates(tenant_id, name);

CREATE TABLE IF NOT EXISTS delivery_settings (
    tenant_id UUID PRIMARY KEY REFERENCES tenants(id),
    whatsapp_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    whatsapp_phone_number_id VARCHAR(100),
    whatsapp_access_token TEXT,
    whatsapp_template_name VARCHAR(100),
    email_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    email_sender VARCHAR(254),
    email_sender_name VARCHAR(200),
    smtp_host VARCHAR(200),
    smtp_port INTEGER,
    smtp_username VARCHAR(254),
    smtp_password TEXT,
    smtp_use_tls BOOLEAN NOT NULL DEFAULT TRUE,
    automatic_delivery BOOLEAN NOT NULL DEFAULT FALSE,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
