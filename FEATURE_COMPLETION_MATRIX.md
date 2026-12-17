# Feature completion matrix

Status reflects code and evidence available on 2026-12-15. “Route verified”
means the authenticated route rendered in Playwright; it does not mean every
operation on that screen has been functionally tested.

| Area | Status | Verified evidence | Remaining work |
|---|---|---|---|
| Authentication and token refresh | Implemented foundation | Live registration, login/refresh, stale-token patient flow; backend tests | Complete authorization matrix and session revocation edge cases |
| Patients | Implemented foundation | Live UI create; duplicate checks; PostgreSQL persistence | Consent UI, broader update/delete and isolation tests |
| Doctors and appointments | Partial | Authenticated routes and APIs render | Exercise all forms, cancellations, validation and persistence cases |
| Test catalogue and parameters | Implemented foundation | Live UI test/parameter creation and PostgreSQL persistence | Clinical professional must approve units/ranges; edit/delete and access tests |
| Orders and invoicing | Implemented foundation | Live UI order creation creates invoice and order items | Multi-test pricing, cancellation and transaction-failure tests |
| Samples | Implemented foundation | UI sample generation, collection and receipt in E2E | State-transition guards and full permission tests |
| Results and authorization | Implemented foundation | UI draft, submission, review and authorization; PostgreSQL verified | Independent reviewer accounts, correction workflow and full role tests |
| Laboratory reports and templates | Implemented foundation | Two owner-configured templates, logo upload, two different generated PDFs | Rich layout editor, PDF version/amendment and authorization audit tests |
| Billing, payments and refunds | Partial | API and UI surfaces present; backend billing rules tests | Full payment/refund/credit/cancellation UI and integration tests |
| Inventory, suppliers and purchases | Partial | Routes and APIs present | End-to-end stock-receipt, batch/expiry and reconciliation tests |
| Staff, branches and roles | Partial | Administration and role routes render | Enforce least privilege across all endpoints and test with distinct users |
| Delivery configuration/history | Configuration only | PostgreSQL settings API and routes | Consent verification, persistent retry queue and actual delivery adapters |
| Notifications | Queue foundation | Authenticated queue/list APIs | Delivery workers, duplicate prevention, retry/backoff and patient consent |
| Backup and restore | Implemented local foundation | Encrypted archive, tamper rejection, fresh DB restore and file hashes | Owner-selected passphrase, retention/off-site policy and clean-host DR exercise |
| Local deployment | Implemented development setup | Compose services healthy; PostgreSQL Flyway schema V7; local file storage | Offline network isolation, restart test for all workflows and installer |
| Windows installation package | Not implemented | No installer artifact | Build and test a customer-operated installer |
| Automated verification | Partial | Build/lint, six backend tests, two Playwright tests | Expand API/role/tenant/payment/module coverage |
| Clinical, privacy and security assurance | Not complete | No independent assurance evidence | Qualified clinical, legal/privacy and security review |

## External release dependencies

- Approved WhatsApp Business and Gmail/SMTP credentials and provider integration.
- Customer-managed backup encryption passphrase and protected retention policy.
- Signed Windows installer and clean Windows installation environment.
- Independent clinical, privacy/legal, and security validation.

See [docs/FINAL_ACCEPTANCE_REPORT.md](docs/FINAL_ACCEPTANCE_REPORT.md) for
module-level statuses, test evidence, screenshot links, and remaining gaps.
