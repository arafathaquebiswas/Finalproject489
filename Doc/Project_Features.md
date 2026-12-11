# SafeStitch Business: features

CSE489 Final Project · Arafat Haque Biswas (24241325) · version 0.9.0 (release candidate)

SafeStitch Business is one Android app and one Django server for a garment company that runs several garment
businesses. Business management is the main product, and safety has two workflows: equipment inspections and
hazards. The app has no AI features.

**Test columns:** *Automated* = server (pytest) or Android unit tests. *Phone* = checked on a Xiaomi Redmi Note 13
(Android 15) on 11 December 2026 ([DEVICE-TEST-REPORT.md](DEVICE-TEST-REPORT.md)).
*Partly* means some parts of the feature were tested on the phone and others were not
([Known_Limitations.md](Known_Limitations.md) §3).

## The 13 features

| # | Feature | What it does | Main code | Automated | Phone |
|---|---|---|---|---|---|
| 1 | Multi-business roles and access | Main Boss, Business Holder, Seller, Operations Staff and Customer; per-business memberships; two extra permissions (verify hazard fixes, post Excel rows); the server checks every request | `backend/core/access.py`, `core/models.py`, `ui/Nav.kt` | `test_isolation` (6), `test_demo_login` (5) | Yes: 8 of 11 demo accounts |
| 2 | CRM and meetings | Buyers, notes, follow-ups, buyer sign-ins; meeting requests and bookings with clash checks, invitees' answers, reminders and outcomes | `backend/crm/`, `ui/CrmScreens.kt` | `test_meetings` (4) | Yes |
| 3 | Catalogue and orders | Size and colour quantities, proposed price and date, revisions agreed with the buyer, one decision per revision even when two people act at once | `backend/orders/`, `ui/OrderScreens.kt` | `test_order_concurrency` (3), worked example | Yes: order placed and confirmed |
| 4 | Purchasing, suppliers and stock | Bills, goods received, payments, material issues; metres, kilograms and pieces kept apart; weighted average cost | `backend/supply/`, `ui/OpsScreens.kt` | Worked example (with a wrong-unit refusal) | **No** |
| 5 | Production and partial delivery | Cutting, sewing, finishing and packing limits, dispatches, returns, pieces still owed | `backend/production/`, `ui/OpsScreens.kt` | `test_production` (2) | Partly: four stages and dispatch; returns not tested |
| 6 | Sales, invoices and collections | Invoices of delivered pieces, payments, advances, credit notes, statements | `backend/sales/`, `ui/MoneyScreens.kt` | Worked example, `test_isolation` | Partly: invoice and payment; credit notes not tested |
| 7 | Capital, cashbook and profit | Owner money, loans, expenses, reversals; decimal money; financing never counts as profit; a missing cost is shown as *Not available*, not 0 | `backend/finance/`, `core/money.py`, `ui/MoneyScreens.kt` | `test_worked_example` (2) | Yes |
| 8 | Messaging and calls | Buyer and team chats, attachments, read receipts, typing, offline outbox; voice and video calls through LiveKit with server-issued tokens | `backend/comms/`, `ui/ChatScreens.kt`, `calls/CallScreen.kt` | `test_comms` (7), `test_realtime_redis` (1) | Partly: messages and a one-person meeting call; phone ↔ emulator video call passed; two phones not tested |
| 9 | Notifications | Inbox written first, live alerts while the app is open, settings per category, optional Firebase push | `backend/notify/`, `notify/Notify.kt` | `test_notifications` (5) | Partly: inbox and live alerts; push not set up |
| 10 | Dashboards | A dashboard for each role; the boss compares businesses and opens the records behind a figure; "Figures as of" time | `backend/analytics/dashboards.py`, `ui/DashboardScreens.kt` | Worked example, `test_isolation` | Yes: every role |
| 11 | Excel | Upload, sheet and column matching, preview with row errors, charts, posting rows as expenses with history, `.xlsx` exports | `backend/analytics/excel.py`, `exports.py` | `test_excel` (7) | Yes |
| 12 | Equipment inspections | QR or barcode scan (also offline), fire and electrical checklists, Pass / Fail / N/A, photos, offline drafts, printable QR labels; a failed critical item opens a hazard | `backend/safety/`, `ui/SafetyScreens.kt`, `sync/Outbox.kt` | `test_safety` | Yes, also with Wi-Fi off |
| 13 | Hazards | Reported → Assigned → Resolved → Verified; return with a reason; fix photo for high and critical hazards; the person who fixed it cannot verify it | `backend/safety/services.py`, `ui/SafetyScreens.kt` | `test_safety` (3 workflow tests) | Yes, report to verification |

## Roles and what they see

| Role | Main work in the app |
|---|---|
| Main Boss | Everything in every business: dashboards, staff and roles, businesses, audit log |
| Business Holder | Their businesses: staff, finance, orders, stock, Excel; can also act as a seller |
| Seller | Buyers, meetings, catalogue, orders, invoices, Excel sheets, messages; can report hazards |
| Operations Staff | Production, stock, safety inspections and hazards, team messages |
| Customer (buyer) | Catalogue, own orders, meetings, invoices and conversations; no staff tools and no safety |

The full role guide is in [OPERATOR-GUIDE.md](OPERATOR-GUIDE.md), and the business rules are in
[BUSINESS-RULES.md](BUSINESS-RULES.md).

## Technologies

- **Android:** Kotlin 2.2, Jetpack Compose (Material 3), Room, WorkManager, CameraX with ZXing, OkHttp,
  LiveKit Android SDK, AndroidX Print, optional Firebase Cloud Messaging.
- **Server:** Python 3.14, Django 6.1, Django REST Framework, Django Channels with Redis, PostgreSQL 17,
  openpyxl, LiveKit server, uvicorn.
- **Tests:** 50 server tests (pytest) and 31 Android unit tests (JUnit), all passing on 11 December 2026.

## Not part of the final app

Live location, real-time movement on maps, indoor navigation and 3D map views were tried in earlier work but
are **not** included, because they did not work reliably on a real phone ([Known_Limitations.md](Known_Limitations.md) §1).
