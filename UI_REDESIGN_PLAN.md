# Volna LabCare UI Redesign Plan

## Existing backend contracts inspected

- Authentication: `/api/public/register`, `/api/public/login`, `/api/public/refresh`, `/api/public/logout`
- Dashboard: `/api/dashboard`
- Patients: `/api/patients`
- Doctors: `/api/doctors`
- Test catalogue: `/api/tests`
- Orders and invoices: `/api/orders`, `/api/invoices`
- Payments: `/api/invoices/{invoiceId}/payments`
- Samples: `/api/samples`
- Results: `/api/results`
- Reports: `/api/reports`
- Inventory: `/api/inventory/items`, `/api/inventory/suppliers`, `/api/inventory/receive`
- Appointments: `/api/appointments`, `/api/appointments/home-collections`
- Administration: `/api/administration/branches`, `/api/administration/staff`
- Subscriptions: `/api/subscriptions`, `/api/subscriptions/plans`
- Notifications: `/api/notifications`
- Platform: `/api/platform`

## Redesign scope

1. Replace prototype shell with a deep-navy collapsible sidebar, grouped navigation and responsive top bar.
2. Add a teal/blue healthcare design system, consistent table surfaces, status chips and local Lucide icons.
3. Build the dashboard from real dashboard, order, invoice, sample, appointment and inventory API responses.
4. Build a professional patient workspace with search, sorting, pagination, registration, editing and deletion.
5. Build test, doctor, order, sample, result and report screens with real API-backed actions.
6. Build billing/invoice pages with real invoices, outstanding balances, payments and cancellation controls.
7. Build inventory and supplier workflows, appointments and home collections.
8. Build staff/branch, subscription, notification and platform administration screens from available APIs.
9. Preserve routes that have no backend implementation rather than exposing dummy navigation.
10. Add reusable loading skeletons, empty states, validation, error retries and confirmation dialogs.

## Verification

- Frontend production build and lint.
- Playwright desktop registration/dashboard workflow.
- Populated and empty API states.
- Responsive 1366x768 and 1920x1080 review.
- Screenshots of every implemented route.
- Backend unit tests and live Docker smoke tests.
