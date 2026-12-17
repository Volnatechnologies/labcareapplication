CREATE TABLE password_reset_tokens (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    token_hash VARCHAR(64) NOT NULL UNIQUE,
    expires_at TIMESTAMPTZ NOT NULL,
    used_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_password_reset_tokens_user ON password_reset_tokens(user_id);
CREATE INDEX idx_password_reset_tokens_expires ON password_reset_tokens(expires_at);

INSERT INTO permissions (code, description) VALUES
('PATIENT_READ', 'View patient records'),
('PATIENT_WRITE', 'Create or update patient records'),
('CLINICAL_WORKFLOW', 'Manage orders, samples, results and reports'),
('BILLING_WRITE', 'Create invoices and process payments'),
('INVENTORY_WRITE', 'Manage inventory and stock'),
('STAFF_ADMIN', 'Manage branches and staff'),
('PLATFORM_ADMIN', 'Manage tenants and platform subscriptions'),
('FINANCE_ADMIN', 'Manage platform billing and finance');

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
JOIN permissions p ON p.code IN (
    'PATIENT_READ',
    'PATIENT_WRITE',
    'CLINICAL_WORKFLOW',
    'BILLING_WRITE',
    'INVENTORY_WRITE',
    'STAFF_ADMIN'
)
WHERE r.name IN (
    'Laboratory Owner',
    'Laboratory Administrator',
    'Branch Manager'
);
