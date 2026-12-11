# SafeStitch Business: final report (release candidate 0.9.0)

Date: 11 December 2026. Scope: the 13 features of the build brief, delivered as one Android app
and one Django server. Campus navigation and AI features are out of scope and not present.

Status words used below:
- **Implemented**: built in the server and the app.
- **Tested**: checked by an automated test, or by driving the app on an Android emulator (API 36) against the local server.
- **Externally unverified**: needs credentials, real phones or a production server that were not available.

## 1. Feature by feature

| # | Feature | Implemented | Automated tests | On the emulator | Externally unverified |
|---|---|---|---|---|---|
| 1 | Multi-business roles and access | Yes: Main Boss, Holder, Seller, Operations, Customer; per-business memberships plus two extra permissions; 404/403 server checks | `test_isolation` (6) | Role home screen for all five roles (debug and shrunk builds). A seller of another business got 404 on a call | — |
| 2 | CRM and meetings | Yes: buyers, notes, buyer logins, meetings with clash check and reminders, invitees' answers | `test_meetings` (4) | On the phone: buyers and notes; booking, customer requests, accept/decline, clash and *… anyway*, invitees' answers, time changes, cancel, outcome saved to the buyer, one-person meeting call | — |
| 3 | Catalogue, orders, concurrency-safe decisions | Yes: revisions, buyer agreement, row lock + revision check + idempotency, 409 naming who decided | `test_order_concurrency` (3), worked example | Not walked through | — |
| 4 | Purchasing, suppliers, stock (M / KG / PCS) | Yes: bills, receipts, payments, issues, weighted average cost, wrong unit refused | Worked example (includes a wrong-unit refusal) | Not walked through | — |
| 5 | Production and partial fulfilment | Yes: stage limits, dispatches, returns, pieces still to deliver | `test_production` (2) | Not walked through | — |
| 6 | Sales, invoicing, collections | Yes: invoices of delivered pieces, payments, advances, credit notes, statements | Worked example, `test_isolation` | Not walked through | — |
| 7 | Capital, cashbook, profit | Yes: decimal money, documented costing method, financing never affects profit, missing cost ≠ 0 | `test_worked_example` (2) | Figures shown on the dashboard | — |
| 8 | Messaging and LiveKit calls | Yes: buyer and team chats, attachments, receipts, typing, offline outbox, voice/video calls with server-issued tokens | `test_comms` (7), `test_realtime_redis` (1) | Live delivery, read receipts. Offline text showed *Waiting to send*, survived a force-stop and was stored once. A video call joined the local LiveKit room (audio + video published). The invited buyer (scripted second participant) could accept; non-invited staff got 404. **Two devices over Wi-Fi:** a real phone (Redmi Note 13, seller) video-called the emulator (buyer). The emulator answered, both published camera and microphone, each received the other's tracks, and the call ended for both after 1:12 (server: ENDED, both LEFT) | Calls over mobile networks (needs a production LiveKit with TURN); push-to-wake for incoming calls |
| 9 | Notifications | Yes: inbox stored first, no duplicates, preferences, optional FCM | `test_notifications` (5) | Badge and banner on a new message and a new meeting request; Inbox works with phone notifications denied; turning a category off in Notification settings stops its alerts and turning it on brings them back | FCM push (no Firebase project or credentials) |
| 10 | Dashboards | Yes: consolidated view and drill-down, "Figures as of", *Not available* vs 0, Excel export | Worked example, `test_isolation` (boss totals reconcile) | Company dashboard rendered with business filters and period presets (debug and shrunk builds) | — |
| 11 | Excel | Yes: upload, sheet choice, header row, mapping, preview, row errors, graphs, permissioned posting with stable ids and history, renamed-copy detection, typed .xlsx exports, boss workbook, formulas untrusted | `test_excel` (7) | On the phone: upload through the file picker, sheet choice, mapping, posting 4 rows (1 refused with its reason), re-post posts nothing, chart, duplicate upload, delete | — |
| 12 | Equipment inspections | Yes: QR or manual code, fire and electrical checklists, Pass/Fail/N/A, photos, offline drafts, checklist version recorded, critical failure opens a hazard | `test_safety` (QR scope, offline resubmission ×2, parallel resubmission, completeness) | FE-001 found from the phone's cache in airplane mode; checklist v1 answered with one Fail and a note; submitted offline; server had 0 before reconnecting and exactly 1 after. Drafts also checked on the shrunk build | Scanning a printed QR label with a real camera; taking photos with a real camera |
| 13 | Hazards | Yes: Reported → Assigned → Resolved → Verified, return with reason, fix photo for high/critical, verifier ≠ resolver, overdue and critical views | `test_safety` (3 workflow tests) | ALP-HZ-00001 reported in the app, assigned, resolved in the app. The resolver's own verify got 403, another person verified it, and the history showed all four steps | — |

## 2. Test results (11 December 2026)

| Check | Result |
|---|---|
| Backend `scripts/dev.sh test` (pytest, PostgreSQL 17, real Redis for the WebSocket test) | **50 passed** in 102 s |
| Android JVM unit tests `./gradlew :app:testDebugUnitTest` | **31 passed**, 0 failed |
| Android debug build `assembleDebug` | Built: `dist/SafeStitch-Business-0.9.0-debug.apk` (103.9 MB, SHA-256 `e7f623680afc95c89aef2de4f1959c60d28adc307f3044d5fe637a6700060aea`), the build tested on the phone |
| Release shrinking (R8) | Passes after one `-dontwarn` rule for a class that LiveKit's WebRTC references but doesn't ship |
| Shrunk build on the emulator (`releaseCheck`, 62.8 MB) | Sign-in for all five roles, dashboard, messages (one copy stored on the server), Safety and inspection drafts, Inbox, sign-out. No crashes recorded |
| Physical phone (Redmi Note 13, Android 15): every role, QR and barcode scanning with the real camera, photos, offline sending, persistence, Excel sheets, meetings, in-app notifications | See [DEVICE-TEST-REPORT.md](DEVICE-TEST-REPORT.md). 17 problems found and fixed, including a camera crash, forms that silently dropped a second entry, and meeting invitees who could not answer |
| Backup and restore drill (`pg_dump` / `pg_restore` / `tar`) | Restored copy matched: same counts of messages, inspections, hazards and users; 93 of 93 private files |

Defects found and fixed during testing:
- Idle WebSockets were dropped every few seconds by a Redis client timeout. Fixed in settings, with a regression test.
- The R8 missing-class error above.
- One test-script error: it typed into a pre-filled username field. The app correctly refused that sign-in. The script was fixed and the sign-in redone.

## 3. Waiting on credentials, devices or decisions

1. **Signed release build**: no upload key exists yet. Run `scripts/create-upload-key.sh` in your own Terminal, then
   build with `-Psafestitch.apiUrl=https://…` ([RELEASE.md](RELEASE.md)).
2. **Production server**: an HTTPS domain, PostgreSQL, Redis and the scheduler process ([RELEASE.md](RELEASE.md) §2).
3. **LiveKit for production**: a `wss://` LiveKit server (self-hosted or LiveKit Cloud) with TURN, plus its key and secret.
4. **Push notifications (FCM)**: a Firebase project, `android/fcm.local.properties` and a server service-account file.
5. **Real phones**: camera scanning, photos, printing, offline sending, Excel sheets, meetings and in-app alerts passed on one phone on 11 December 2026 ([DEVICE-TEST-REPORT.md](DEVICE-TEST-REPORT.md)). Push and calls between two real phones are still to do. (A phone ↔ emulator video call over Wi-Fi passed on 11 December 2026.)

## 4. Known limitations and assumptions

- One company per server. Businesses can be added in the app but not renamed or deactivated there.
- VAT and other taxes are not modelled. There is one currency per company.
- Posting spreadsheet rows creates operating expenses only (see [BUSINESS-RULES.md](BUSINESS-RULES.md) §8).
- CRM, orders, production, dispatch, invoicing, payments and cashbook were walked through on a phone on
  11 December 2026, and so were Excel sheets and meetings. Purchasing, returns and credit notes were not
  ([DEVICE-TEST-REPORT.md](DEVICE-TEST-REPORT.md) §6). A short manual pass with real staff is still recommended.
- The demo seed (`[DEV SEED]`) is for development only and must not be run on a real server.
- The source is in git. The debug APK is not: it stays in the git-ignored `dist/` folder because it is larger than GitHub's 100 MB file limit. Build it with `./gradlew :app:assembleDebug`.
