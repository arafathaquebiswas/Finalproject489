# AI-assisted files

Arafat Haque Biswas (24241325) · CSE489 Final Project · SafeStitch Business

This is the full list behind section 4 of my [AI declaration](AI_Declaration.txt).

**How the files were made.** Claude (through Claude Code) generated or changed **most of the files in this
repository**, following my written brief (P100) and my later prompts. I directed the work, reported problems
and tested the app on my phone together with Claude. ChatGPT did not write any file. It helped me plan, improve my
prompts and understand errors.

**Where to check.** Every path below exists in this repository (checked with `git ls-files` on 11 December
2026). "Fixed on 11 Dec" refers to the numbered problems in [DEVICE-TEST-REPORT.md](DEVICE-TEST-REPORT.md)
§5. In the Android tables, paths are relative to `android/app/src/main/java/com/safestitch/business/`.

---

## 1. Android app: core and data

| File | What Claude contributed |
|---|---|
| `AppCore.kt` | Application start, the shared app objects (API client, session, local database, outbox, live socket), sign-in state, sign-out with optional wipe of this account's data, unread badges, and the main activity |
| `data/Api.kt` | Server client on OkHttp: JSON requests, file uploads and downloads, timeouts, and turning server errors into readable `ApiException` messages |
| `data/Session.kt` | What the phone remembers between launches: server address, the sign-in token (encrypted with an AES-GCM key in the Android Keystore), the signed-in person, their businesses and permissions (`Cap`) |
| `data/Local.kt` | The Room database on the phone: the outbox of unsent requests, unfinished inspection drafts, and a cache of the lists needed offline; separate storage for each account |
| `data/Format.kt` | Money, date and quantity formats, checks on typed money and quantities, singular and plural wording (fixed on 11 Dec, problem 10) |
| `data/Json.kt` | Small helpers to read and build JSON safely |
| `sync/Outbox.kt` | Offline queue: requests and photos are saved first and sent in order by WorkManager when the network is back, each with its own key so nothing is applied twice |
| `realtime/EventSocket.kt` | The live WebSocket connection while the app is open: new messages, receipts, typing, call invitations, order changes and alerts, with retry |
| `notify/Notify.kt` | Phone notifications and optional Firebase push (`PushService`) |
| `calls/CallScreen.kt` | Voice and video call screen with LiveKit: joining, mute, camera on and off, hang up, permission checks |

## 2. Android app: screens (`ui/`)

| File | Screens and what Claude contributed |
|---|---|
| `ui/Nav.kt` | The list of every screen, the back stack, the role-based home tiles (`tilesFor`), account page, outbox page and incoming-call banner. Fixed on 11 Dec: a closed screen now forgets its saved state (problem 4, the silent data loss) |
| `ui/AuthScreens.kt` | Sign-in, the demo-account list on debug builds, server address, first-run company setup, password change |
| `ui/Components.kt` | Shared building blocks: loading and error boxes, buttons that block double taps, forms, date fields, dialogs, the business picker, taking and picking photos, opening the app's Settings page (problems 1–3), downloads, Excel export sharing and charts |
| `ui/SafetyScreens.kt` | QR and barcode scanner (CameraX + ZXing), QR label image and printing, offline equipment lookup, inspections, hazards, the attention list and equipment pages. Fixed on 11 Dec: barcodes (problem 5), website QR codes (6), old error text (7), label printing (8), long labels (9), the Inspections tab (11) |
| `ui/CrmScreens.kt` | Buyers, new buyer, buyer page, meetings, new meeting and meeting page. Fixed on 11 Dec: *Change time* only for the seller side (14), invitees' answers (15), time changes (16, 17) |
| `ui/OrderScreens.kt` | Catalogue, garments, new order, orders, order page, order revision |
| `ui/OpsScreens.kt` | Purchasing and suppliers, bills, goods received, material issue, supplier payments, production jobs, dispatch and sales returns |
| `ui/MoneyScreens.kt` | Invoices, new invoice, payments, buyer statements, finance (cashbook), capital and loans, expenses |
| `ui/DashboardScreens.kt` | Dashboards for each role, records behind a figure, Excel sheets and datasets. Fixed on 11 Dec: delete hidden after rows are posted (problem 13) |
| `ui/ChatScreens.kt` | Conversation list, new team conversation, chat page with attachments and receipts |
| `ui/AdminScreens.kt` | Businesses, staff and roles, audit log, inbox, notification settings |
| `ui/Theme.kt` | Colours and Material 3 theme |

## 3. Android app: build, resources and tests

| File | What Claude contributed |
|---|---|
| `android/app/build.gradle.kts` | App build: debug, release and `releaseCheck` builds, server address per build, release signing from the Keychain, Room schema export |
| `android/build.gradle.kts`, `android/settings.gradle.kts`, `android/gradle.properties`, `android/version.properties` | Project build settings and version |
| `android/gradle/libs.versions.toml` | Library versions (Compose, Room, CameraX, ZXing, WorkManager, OkHttp, LiveKit, Firebase) |
| `android/app/proguard-rules.pro` | Shrinking rules, including the `-dontwarn` rule for a class LiveKit's WebRTC references but does not ship |
| `android/app/schemas/com.safestitch.business.data.LocalDb/1.json` | Generated schema of the phone database |
| `android/app/src/main/AndroidManifest.xml` | Permissions (camera, microphone, notifications, network), activity, push service, file sharing |
| `android/app/src/main/res/...` (drawable, mipmap, values, xml) | App and notification icons (vector), colours, strings, theme, backup rules, file-sharing paths, network security settings |
| `android/app/src/debug/res/xml/network_security_config.xml`, `android/app/src/releaseCheck/res/xml/network_security_config.xml` | Allow plain HTTP to the development server only in debug and check builds |
| `android/app/src/test/.../data/ApiClientTest.kt` | 7 tests of the server client and error handling |
| `android/app/src/test/.../data/FormatTest.kt` | 7 tests of money, dates and wording |
| `android/app/src/test/.../data/JsonTest.kt` | 6 tests of the JSON helpers |
| `android/app/src/test/.../ui/ScannerTest.kt` | 4 tests of the scanner: code checks and sideways images (added on 11 Dec) |
| `android/app/src/test/.../ui/ScreenRulesTest.kt` | 7 tests of screen rules: finding equipment offline in the right business, codes that are not SafeStitch codes, who may move a meeting, and keeping a meeting's length |
| `android/gradlew`, `android/gradlew.bat`, `android/gradle/wrapper/*` | Standard Gradle wrapper files (generated, not written by hand) |

## 4. Django server (`backend/`)

| Folder or file | What Claude contributed |
|---|---|
| `backend/config/settings.py`, `urls.py`, `asgi.py`, `wsgi.py` | Server settings (PostgreSQL, Redis, private file storage, token lifetime, demo sign-in switch, LiveKit), the `/api/v1/` routes, and the ASGI entry for WebSockets. A Redis timeout that dropped live connections was fixed here |
| `backend/core/models.py` | Company, Business, User (Main Boss, Customer), Membership with roles, API tokens, audit events, stored files, numbering |
| `backend/core/access.py` | The single place that maps roles to permissions; every view checks it |
| `backend/core/auth.py` | Sign-in tokens: random, stored only as SHA-256 hashes, expiry that moves forward with use |
| `backend/core/views.py`, `urls.py` | First-run setup, sign-in and sign-out, demo-account list, password change, businesses, staff and roles, people, file upload and download, audit log |
| `backend/core/files.py` | Private file storage: the real file type is checked from its first bytes, and files are read only through a permission check |
| `backend/core/money.py` | Decimal money and quantities with one documented rounding rule |
| `backend/core/api.py`, `audit.py`, `realtime.py`, `ws_auth.py` | Shared API helpers, the audit record, live events to each user's devices, WebSocket sign-in with the same token |
| `backend/core/management/commands/seed_dev.py` | The `[DEV SEED]` demo company with two businesses and every role; refuses to run unless debug is on |
| `backend/core/management/commands/run_scheduler.py` | Background jobs: meeting reminders, missed calls, push sending and retries, overdue hazards |
| `backend/crm/` (`models.py`, `views.py`, `meetings.py`, `access.py`, `urls.py`) | Buyers, notes, buyer sign-ins, meeting requests and bookings with clash checks, invitees' answers, outcomes |
| `backend/orders/` (`models.py`, `services.py`, `views.py`, `access.py`, `urls.py`) | Catalogue, orders, revisions agreed with the buyer, decisions that are safe when two people act at once |
| `backend/supply/` (`models.py`, `services.py`, `views.py`, `urls.py`) | Suppliers, bills, goods received, material issues, stock in metres, kilograms and pieces with weighted average cost |
| `backend/production/` (`models.py`, `services.py`, `views.py`, `urls.py`) | Production jobs, stage limits, dispatches and returns |
| `backend/sales/` (`models.py`, `services.py`, `views.py`, `urls.py`) | Invoices, payments, advances, credit notes, statements |
| `backend/finance/` (`models.py`, `services.py`, `reports.py`, `views.py`, `urls.py`) | Capital, loans, cashbook, expenses, profit and the costing method |
| `backend/comms/` (`models.py`, `services.py`, `calls.py`, `consumers.py`, `routing.py`, `views.py`, `urls.py`) | Buyer and team conversations, messages, receipts, the WebSocket, and LiveKit call rooms with server-issued tokens |
| `backend/notify/` (`models.py`, `service.py`, `push.py`, `views.py`, `urls.py`) | Inbox entries written first, notification settings, optional Firebase push |
| `backend/analytics/` (`models.py`, `dashboards.py`, `excel.py`, `exports.py`, `access.py`, `views.py`, `urls.py`) | Dashboards, Excel upload and column matching, posting rows as expenses, charts, `.xlsx` exports |
| `backend/safety/` (`models.py`, `services.py`, `checklists.py`, `access.py`, `views.py`, `urls.py`) | Equipment, QR code lookup (`find_equipment`), checklists, inspections, hazards and their workflow. Fixed on 11 Dec: website QR codes get their own message (problem 6) |
| `backend/*/migrations/` (17 files) | Database tables for every app, and `safety/migrations/0002_seed_checklists.py` with the fire and electrical checklists |
| `backend/requirements.txt`, `pytest.ini`, `.env.example`, `manage.py` | Dependencies, test settings, a sample settings file without secrets, the Django command |

## 5. Server tests (`backend/tests/`, 50 tests)

| File | What it tests |
|---|---|
| `conftest.py`, `helpers.py` (and `backend/conftest.py`) | Test setup and a two-business company with every role |
| `test_isolation.py` | One business cannot see another's records, and the boss's totals add up |
| `test_order_concurrency.py` | Two people deciding the same order at once |
| `test_worked_example.py` | The costing worked example from the business rules, including a wrong unit |
| `test_production.py` | Production stage limits |
| `test_meetings.py` | Meetings, clashes, answers and time changes |
| `test_excel.py` | Excel upload, mapping, posting and exports |
| `test_notifications.py` | Inbox, no duplicates, settings |
| `test_comms.py` | Messages, receipts, calls and who may join |
| `test_realtime_redis.py` | The WebSocket against a real Redis (the timeout fix) |
| `test_safety.py` | QR scope, offline resubmission, hazard workflow |
| `test_demo_login.py` | The demo-account list is shown only when allowed |

## 6. Scripts

| File | What Claude contributed |
|---|---|
| `scripts/dev.sh` | One command that starts PostgreSQL, Redis, LiveKit, migrations, the API and the scheduler; also `seed`, `test`, `status` and `stop`. Fixed on 11 Dec: the error on Ctrl+C (P105) |
| `scripts/create-upload-key.sh` | Creates the Android release upload key; the password goes to the macOS Keychain and never to a file |

## 7. Documents

| File | What Claude contributed |
|---|---|
| `README.md` | Project overview, features, technologies, how to run it, demo accounts |
| `AI-USE.md` | Short AI-use note (written from the assistant's side; my own declaration is in `Doc/AI_Declaration.txt`) |
| `docs/BUSINESS-RULES.md`, `OPERATOR-GUIDE.md`, `RELEASE.md`, `FINAL-REPORT.md`, `DEVICE-TEST-REPORT.md` | Business rules, a guide for each role, release and backups, the final report and the phone test report |
| `docs/AI_Declaration.txt` and everything in `Doc/` | This declaration, the prompt records collected from my Claude Code conversation files, and the submission documents |
| `.gitignore` | Keeps secrets, keystores, local settings, build output and the APK out of Git |

## 8. What did not come from AI

- The project idea, the choice of features and the decisions about what to keep or leave out were mine.
- Every prompt in [AI_Prompts_Complete.md](AI_Prompts_Complete.md) was typed or pasted by me.
- The answers to Claude's questions (for example P015, P073, P120, P122) were my decisions.
- During phone testing I held the phone and pointed its camera at the test codes (P110–P112).
- My 3D map attempts were my own work outside these conversations, and they are not in the final app.
