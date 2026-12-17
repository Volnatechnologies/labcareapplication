# Known Limitations

- PostgreSQL Docker and Flyway migrations now run locally on host port `5433`.
- Refresh-token issuance, logout and basic rotation exist; family reuse detection and Redis-backed revocation need hardening.
- Permission checks are not yet applied granularly to every endpoint; authentication and principal-scoped tenant queries are implemented.
- Frontend operational pages are routed and API-backed, but order/payment/sample/result forms remain partially generic.
- PDF generation produces a real PDF response, but report files are not yet stored in S3-compatible object storage.
- SMS/email providers are queued in the database but external provider credentials and delivery workers remain environment-dependent.
- AWS provisioning, HTTPS, secrets management, monitoring and CI/CD runtime deployment remain pending.
- Automated backup restore has scripts prepared but restoration was not yet executed to a clean test database in this session.
- Independent security, clinical, privacy/legal and regulatory review remains required.
