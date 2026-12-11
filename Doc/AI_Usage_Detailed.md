# How AI helped in each part of my project

Arafat Haque Biswas (24241325) · CSE489 Final Project · SafeStitch Business

This is the detailed version of section 3 of my [AI declaration](AI_Declaration.txt). For each part of the
project I write what I wanted, how Claude helped, what went wrong and where it stands now. Prompt numbers
(P001, P002, …) point to the full text in [AI_Prompts_Complete.md](AI_Prompts_Complete.md). Test results
come from [FINAL-REPORT.md](FINAL-REPORT.md) and [DEVICE-TEST-REPORT.md](DEVICE-TEST-REPORT.md).

**About ChatGPT:** I used ChatGPT for planning, for improving my prompts to Claude, and for understanding errors
and finding possible solutions when I could not explain a problem well. It did not write the app's code; Claude
made all the code changes. My ChatGPT chats are not on my computer (see
[AI_Prompts/ChatGPT_Prompts.md](AI_Prompts/ChatGPT_Prompts.md)).

**Status words:** *Works, tested on my phone* means it was checked on my Redmi Note 13 on 11 December 2026.
*Automated tests only* means it passed the tests but was not tried on a phone.

---

## 1. Project planning and requirement analysis

- **What I wanted:** a clear plan for my app and diagrams for my milestones.
- **How Claude helped:** it studied my first SafeStitch app and drew the wireflow diagrams (P001–P005), an ER
  diagram (P010–P012), and later wrote down the rules and assumptions of the final app in
  [BUSINESS-RULES.md](BUSINESS-RULES.md).
- **How ChatGPT helped:** when my requirements were not clear, I used ChatGPT to organise them into a better
  prompt before giving it to Claude.
- **Problems:** my plan changed several times: from a safety inspection app (15–30 Nov), to Campus Navigator
  (1–5 Dec), to SafeStitch Business (10–11 Dec, brief P100). I also sent the same long wireflow prompt twice
  (P002, P005).
- **Result:** the 13-feature brief in P100 became the final app.

## 2. Android application development

- **What I wanted:** one Android app for every role.
- **How Claude helped:** it wrote the whole app in `android/`: Kotlin, Jetpack Compose, Room for local data,
  WorkManager for sending in the background, CameraX with ZXing for scanning, OkHttp for the server and LiveKit
  for calls.
- **Problems:** the earlier app's builds failed because of a missing debug keystore (P007). The final app's
  shrunk release build failed because of a missing LiveKit class until one `-dontwarn` rule was added.
- **Result:** works, tested on my phone. The debug build is 103.9 MB.

## 3. Kotlin and Jetpack Compose

- **What I wanted:** a modern Android UI, and to understand it for my viva.
- **How Claude helped:** it wrote every screen as a Compose function (for example `SafetyScreen`,
  `OrdersScreen`, `ChatScreen`) and shared parts in `ui/Components.kt`. I asked many questions to understand
  where things are in my code (P087–P096 and P098 for the 50% milestone, P114–P117 for the final app).
- **Result:** works. I still need to read the code myself to be ready to change it in the viva
  ([Viva_Preparation.md](Viva_Preparation.md)).

## 4. UI design and application navigation

- **What I wanted:** a home screen that shows each person only what their role may use.
- **How Claude helped:** `ui/Nav.kt` keeps its own list of screens (a back stack) and builds the home tiles for
  each role (`tilesFor`). Earlier, Claude drew my wireflow diagrams.
- **Problems found on my phone:** labels squeezed into single letters next to long values, "1 open hazards",
  and an empty *Inspections* tab shown to sellers. All were fixed (problems 9–11 in the device report).
- **Remaining:** the fourth Safety tab is partly cut off on my screen (the row scrolls), and once the Main
  Boss home opened part-way down.

## 5. Django backend development

- **What I wanted:** one server that keeps all data and checks every permission.
- **How Claude helped:** it wrote the Django 6.1 server in `backend/`, with one app per area: `core`, `crm`,
  `orders`, `supply`, `production`, `sales`, `finance`, `comms`, `notify`, `analytics` and `safety`. It also
  wrote `scripts/dev.sh`, which starts PostgreSQL, Redis, LiveKit and the server with one command.
- **Problems:** stopping the server with Ctrl+C gave an error (P105). Idle live connections were dropped every
  few seconds because of a Redis timeout. Claude fixed both and added a test for the second.
- **Result:** works on my Mac. No production server yet.

## 6. Database models and migrations

- **What I wanted:** a database for all the business and safety records.
- **How Claude helped:** it wrote the models (`models.py` in each backend app) and 17 migration files for
  PostgreSQL 17, including the fire and electrical checklists (`safety/migrations/0002_seed_checklists.py`).
  On the phone it made a small Room database (`data/Local.kt`). Earlier it extended my ER diagram (P011, P012).
- **Result:** works. Money is stored as decimals, never as floating-point numbers (`core/money.py`).

## 7. Authentication and role-based access

- **What I wanted:** five roles (Main Boss, Business Holder, Seller, Operations Staff, Customer), and demo
  accounts I can tap to sign in during my presentation (P104, P109).
- **How Claude helped:** `core/access.py` maps each role to its permissions, and every server view checks
  them. Sign-in tokens are stored only as hashes on the server (`core/auth.py`) and encrypted with an Android
  Keystore key on the phone (`data/Session.kt`). The demo list appears only on debug builds with demo sign-in
  turned on.
- **Problems:** in my earlier app the roles were not what I wanted (P014, P015), and Campus Navigator had no
  sign-in screen (P072, P073). In the final app I could not find where roles are managed (P115). It is the
  *Staff & roles* tile, but there is no "change role" button.
- **Result:** works, tested on my phone for 8 of the 11 demo accounts. 6 server tests check that one business
  cannot see another's data.

## 8. API development and integration

- **What I wanted:** the app and the server to talk reliably.
- **How Claude helped:** a REST API under `/api/v1/` (each backend app has a `urls.py`), and `data/Api.kt` on
  the phone, which turns server errors into messages a person can read.
- **Problems:** in Campus Navigator, staff features did not show because the service was not running (P073).
  I once typed the label `demo.admin.password=` as part of a password (P085). A phone reaches the server on my
  Mac only when the Mac's address is set in the app and in the server's allowed hosts.
- **Result:** works on my local Wi-Fi. HTTPS on a real server is not set up.

## 9. QR code generation and scanning

- **What I wanted:** scan an equipment label to open its checklist.
- **How Claude helped:** the app makes and prints a label whose QR code holds
  `SAFESTITCH:EQ:<business>:<code>` (`ui/SafetyScreens.kt`). The scanner uses CameraX and ZXing, and the server
  finds the equipment in `safety/services.py` (`find_equipment`).
- **Problems:** this took me almost a full week in total. On 30 Nov the scanner did not work on my phone or
  laptop (P014, P018, P019); the emulator camera is fake. I asked how the app knows our QR codes from random ones
  (P029) and who creates them (P030, P031). On 11 Dec a website QR code got the wrong message, an old error
  stayed on screen and there was no way to print a label.
- **Result:** works, tested on my phone with real, unknown, damaged and other businesses' codes. Typical scan
  time is 5–7 seconds.

## 10. Barcode scanning

- **What I wanted:** to read plain barcodes on equipment as well as QR codes.
- **How Claude helped:** the scanner now reads QR, Data Matrix, Code 128/39/93, EAN-13/8, UPC-A and ITF, also
  when the phone is held sideways. 4 unit tests were added (`ScannerTest.kt`).
- **Problem:** before the fix on 11 Dec, barcodes were not read at all.
- **Result:** works, tested on my phone (Code 128, Code 39, EAN-13).

## 11. Camera integration and photo evidence

- **What I wanted:** photos as evidence for inspections and hazards.
- **How Claude helped:** the app takes a photo, makes it upright and at most 1600 px, and uploads it
  (`ui/Components.kt`). The server checks the real file type and keeps photos private (`core/files.py`).
- **Problems:** the app crashed when the camera permission was refused. Then there was no way back to the camera
  after a permanent refusal, and Back from Settings went to the wrong place (problems 1–3).
- **Result:** works, tested on my phone. *Choose photo* from the gallery was not tested.

## 12. Offline data storage and synchronisation

- **What I wanted:** inspections and messages that are not lost without a connection.
- **How Claude helped:** unfinished inspections, a queue of requests to send and a copy of the equipment list
  are kept on the phone (`data/Local.kt`). `sync/Outbox.kt` sends the queue when the network is back. Each
  request carries a key, so the server never saves it twice.
- **Problems:** on 5 Dec, another user could continue someone else's unfinished inspection (fixed, P076). On
  11 Dec my phone showed a serious bug: a form opened again reused the old key, so the server silently saved
  nothing while the app said "Recorded" (problem 4).
- **Result:** works, tested on my phone with Wi-Fi off. On mobile data the first offline lookup takes about
  20 seconds.

## 13. Live location tracking (attempt)

- **What I wanted:** to show a person's live position near the fire exits (Campus Navigator).
- **What I asked:** P043, P044, P045 and P072, with my answer in P073.
- **How Claude helped:** it added turn-by-turn directions and rerouting, and made the dot move forward and back
  with step counting. It passed the tests on the emulator.
- **Problem:** on my real phone the arrow turned but the dot did not move properly. Indoor GPS is weak.
- **Result:** **not finished, not in the final app.**

## 14. Indoor navigation and 3D map views (attempt)

- **What I wanted:** navigation on building blueprints that an administrator uploads (P036), and 3D map views.
- **How Claude helped:** it built blueprint navigation for Campus Navigator in my 50% milestone.
- **3D map views:** I tried these myself outside my Claude Code conversations, so there is no prompt record.
  I could not make them work well enough.
- **Result:** **not finished, not in the final app.** I left them out because they did not work reliably on a
  real phone.

## 15. Business management features

- **What I wanted:** one company with several garment businesses, each with its own staff and records.
- **How Claude helped:** Company → Business → Membership in `core/models.py`. A Main Boss sees every business,
  and a person can have different roles in different businesses.
- **Result:** works, tested on my phone with two demo businesses (ALP and BRV).
- **Limitation:** businesses can be added in the app but not renamed or deactivated. One company per server.

## 16. Customer relationship management (CRM)

- **What I wanted:** buyers, notes, follow-ups and buyer sign-ins.
- **How Claude helped:** `backend/crm/` and `ui/CrmScreens.kt`.
- **Result:** works, tested on my phone (new buyer, status change, note, message).

## 17. Orders and production management

- **What I wanted:** customer orders, seller decisions and production up to dispatch.
- **How Claude helped:** `orders/services.py` handles revisions the buyer must agree to, and a decision is
  applied only once even when two people act at the same time. `production/services.py` checks that later
  stages never exceed earlier ones.
- **Result:** works, tested on my phone: an order for 300 T-shirts was placed, confirmed, produced through four
  stages and dispatched. The server refused packing more than was finished. Returns were not tested on the
  phone.

## 18. Inventory and stock management

- **What I wanted:** fabric in metres and kilograms, garments in pieces, and supplier bills.
- **How Claude helped:** `supply/services.py`, with weighted average cost. A wrong unit is refused.
- **Result:** automated tests only. Stock receipts, material issues and supplier bills were **not tested on my
  phone**.

## 19. Sales, invoices and payments

- **What I wanted:** invoices for delivered pieces, payments, advances and credit notes.
- **How Claude helped:** `sales/services.py` and `ui/MoneyScreens.kt`.
- **Result:** works, tested on my phone (invoice ALP-INV-00001 for BDT 66,000 and a BDT 30,000 payment).
  Credit notes were not tested on the phone.

## 20. Financial dashboards and cashbook

- **What I wanted:** capital, loans, expenses and profit for each business, and a dashboard for the boss.
- **How Claude helped:** `finance/` and `analytics/dashboards.py`. Financing never changes profit, and a
  missing cost shows *Not available*, not zero.
- **Problem:** the cashbook did not save a second entry (the offline-key bug in section 12).
- **Result:** works, tested on my phone, including reversing an entry.

## 21. Equipment inspections

- **What I wanted:** short fire and electrical checklists with Pass / Fail / N/A and photos.
- **How Claude helped:** `safety/` on the server and `InspectScreen` on the phone. A failed critical item opens
  a hazard by itself.
- **Result:** works, tested on my phone, also with Wi-Fi off.

## 22. Hazard reporting and corrective actions

- **What I wanted:** report a hazard, assign it, fix it and have someone else verify it. I first asked for
  hazard reporting in my earlier app ("build hazard reporting", P026).
- **How Claude helped:** Reported → Assigned → Resolved → Verified in `safety/services.py`. The person who fixed
  it cannot verify it.
- **Result:** works, tested on my phone from report to verification.

## 23. Messaging

- **What I wanted:** buyer–seller chats and staff group chats.
- **How Claude helped:** `backend/comms/` and `ui/ChatScreens.kt`, with attachments, read receipts and an
  offline outbox.
- **Problems:** I asked how to create groups such as All Staff or All Sellers (P115). Groups exist, but members
  are chosen one by one.
- **Result:** works, tested on my phone. **There are no automatic groups**, and a group is limited to one
  business.

## 24. Voice and video calls

- **What I wanted:** calls from a chat or a meeting.
- **How Claude helped:** the server gives each invited person a call token (`comms/calls.py`), and the phone
  joins with LiveKit (`calls/CallScreen.kt`).
- **Result:** a video call from my phone to the emulator over Wi-Fi worked. **Not tested:** calls between two
  real phones, voice calls, calls from a chat, and calls over mobile data (they need a production LiveKit server).
  A group video shows only one other person's camera.

## 25. Meeting scheduling

- **What I wanted:** buyers request meetings, sellers book them, with clash checks and reminders.
- **How Claude helped:** `crm/meetings.py`. On 11 Dec I asked to finish the parts not yet tested (P118).
- **Problems found on my phone:** customers were offered *Change time*, which always failed; invited people
  could not answer; saving the same time sent "Meeting moved"; and a refused change closed the form and lost
  the meeting's length (problems 14–17).
- **Result:** works, tested on my phone after the fixes.

## 26. Notifications

- **What I wanted:** alerts for orders, messages, meetings, calls and critical hazards.
- **How Claude helped:** `backend/notify/` stores every alert in an inbox first. People can turn categories off.
- **Result:** the inbox and live alerts while the app is open work, tested on my phone. **Phone notifications
  when the app is closed are not set up**, because they need a Firebase project.

## 27. Excel import and export

- **What I wanted:** upload spreadsheets, make charts and export records.
- **How Claude helped:** `analytics/excel.py` and `analytics/exports.py` (openpyxl).
- **Problem:** a sheet whose rows were posted still offered *Delete* (problem 13).
- **Result:** works, tested on my phone with a 6-row test file. The chart total shows 67,600.5 without the
  second decimal.

## 28. Automated testing

- **How Claude helped:** it wrote 50 server tests (pytest, `backend/tests/`) and 31 Android unit tests
  (`android/app/src/test/`), and added tests after fixes.
- **Result:** all 50 and all 31 passed on 11 Dec 2026. Tests show what was checked, not that there are no bugs.

## 29. Android emulator testing

- **How Claude helped:** it drove the app on an Android emulator (API 36), including the shrunk release build.
- **Problems:** the emulator camera is fake, so QR codes cannot be tested there (P018). An emulator shut down
  by itself once, and a second emulator could not start because my Mac had too little storage.
- **Result:** I moved camera, scanning and photo tests to my phone.

## 30. Physical Android phone testing

- **What I asked:** P108 (I gave Claude access to my phone and Mac) and P109 (test every role on my phone).
  My answers P110–P112 were given while I pointed my phone at the test QR codes.
- **Result:** 17 problems were found and fixed on my Redmi Note 13 (Android 15). Everything tested is in
  [DEVICE-TEST-REPORT.md](DEVICE-TEST-REPORT.md), including what was **not** tested.

## 31. Debugging and error handling

- **How Claude helped:** I pasted error messages (P007, P102, P103, P105) and described problems in my own
  words (P018, P037, P043). The app shows server errors as readable messages instead of crashing.
- **How ChatGPT helped:** when I could not understand an error or explain it properly, I asked ChatGPT what it
  meant and what the possible solutions were, and then gave Claude a clearer prompt.
- **Lesson:** pasting the exact error worked much better than writing "not working".

## 32. Application builds and APK generation

- **How Claude helped:** Gradle builds, installing the app on my phone again after every fix, and checking the
  shrunk release build (62.8 MB) on the emulator.
- **Remaining:** the signed release build stops because I have not created my upload key. "Permission denied"
  in P102 happened because I ran the script in my old project folder. The debug APK (103.9 MB) is not in Git
  because it is larger than GitHub's 100 MB limit.

## 33. Documentation

- **How Claude helped:** it wrote the README, the documents in `docs/` and this `Doc/` folder from my
  conversation records and test reports (P121, P123). I gave it my instructor's requirements and answered its
  questions (P122).
- **What I must still do:** read the declaration, sign it and add my video links.

## 34. Git and GitHub

- **What I asked:** P013 (submission rules), P075–P080 (the 50% milestone repository), P119–P120 (this
  repository).
- **Problem:** on 5 Dec GitHub showed Claude next to my name on my 50% milestone repository because one commit
  message had a `Co-Authored-By` line (P079). I turned off automatic co-author lines (P080).
- **Result:** this repository's commits are under my own name with no AI co-author line, and no AI account is a
  collaborator.
