# Development status

**Last verified:** 2026-12-15  
**Release decision:** Development/MVP only; not commercially or clinically ready.

## Current implementation

- React 19/TypeScript frontend and Spring Boot backend run locally with Docker Compose and PostgreSQL 16.
- Flyway migrations V1–V7 validated against the local PostgreSQL database.
- Authentication/refresh, patient and catalogue workflows, orders/invoices, sample collection, result draft/review/authorization, report release, PDF generation, and template configuration have implementation foundations.
- Result saving now validates selected sample ownership, configured parameters, status transitions, submitted completeness and authorized-result overwrite attempts.
- Report generation requires explicit report authorization and every result authorized. Generated PDFs are stored in PostgreSQL; uploaded logo images use local persistent storage.
- Report templates store owner-editable font, color, margin, header/footer, patient-column and signature-alignment settings. PDF generation applies the configured values.
- Patient duplicate detection handles optional phone/email values without PostgreSQL null-parameter type errors.
- Encrypted local database-and-file backup and fresh-database restore scripts are available; automated tamper, row-count and file-hash checks passed.
- Frontend Docker context excludes `node_modules`, build output and test artifacts.

## Verification run

- `frontend`: `npm run build` passed.
- `frontend`: `npm run lint` passed without warnings.
- `backend`: `.\mvnw.cmd test` passed (6 tests).
- Playwright: combined suite passed (2 tests); all 32 application paths navigated and captured at 1366x768 and 1920x1080.
- Playwright clinical workflow passed: creates fictional test parameters and ranges, logo and two templates, patient/order/sample, UI-entered draft values, review/authorization and two PDF reports.
- PDF text extraction confirmed the two custom headers, parameter values/ranges and logo images.
- Backup restore test passed against the final demonstration data and a fresh temporary database/storage directory; tampered archive rejected; database row counts and local-file hashes verified.
- PostgreSQL and backend container restarts preserved the demo patient, test, two orders, two authorized results and two stored PDFs; backend health returned to `UP`. Full host reboot persistence remains unverified.
- Docker frontend returned HTTP 200; backend health returned `UP`; PostgreSQL was healthy and Flyway was current at version 7.

Detailed per-module evidence is in [docs/FINAL_ACCEPTANCE_REPORT.md](docs/FINAL_ACCEPTANCE_REPORT.md).

## Still incomplete

- Live Gmail/SMTP or official WhatsApp Business delivery, recipient/consent verification, retries, deduplication and delivery history.
- Complete role- and branch-level authorization, tenant-isolation integration tests and audit assurance.
- Complete CRUD/financial/inventory/appointment and module-specific browser/API test coverage.
- Drag-and-drop report layout editing and independent clinical approval of formats, ranges, units, flags and signatories.
- Backup scheduling, retention policy, owner-managed passphrase lifecycle, off-site storage and clean-machine disaster recovery.
- Offline network-disconnection and computer-restart workflow verification.
- Signed Windows installation package and clean Windows installation test.
- Independent security, privacy/legal and clinical validation.

No commercial readiness claim is made.
