# Viva preparation: SafeStitch Business

Arafat Haque Biswas (24241325) · CSE489 Final Project

Notes to help me explain and change my code. Every file and function named here exists in this repository.
Android paths are relative to `android/app/src/main/java/com/safestitch/business/`.

## 1. The project in one minute

SafeStitch Business is an Android app with a Django server for a garment company that owns several garment
businesses. The Main Boss sees everything; each business has holders, sellers and operations staff; buyers
(customers) sign in to order. It covers buyers and meetings, orders, stock, production, invoices and payments,
cash and profit, chat and calls, notifications, dashboards and Excel, plus two safety workflows: equipment
inspections with QR codes and hazard reports. Inspections work offline.

## 2. How the parts talk to each other

```text
 Android app (Kotlin + Jetpack Compose)                        Django server (backend/)
 ┌───────────────────────────────────┐   HTTP + JSON          ┌──────────────────────────────┐
 │ ui/*Screens.kt  (what you see)    │ ─────────────────────▶ │ /api/v1/...  (urls.py)       │
 │ data/Api.kt     (OkHttp client)   │   Authorization:       │ views.py → services.py       │
 │ data/Session.kt (token, roles)    │   Bearer <token>       │ core/access.py (permissions) │
 │ sync/Outbox.kt  (offline queue)   │                        │ models.py → PostgreSQL 17    │
 │ data/Local.kt   (Room on phone)   │   WebSocket /ws/events/│                              │
 │ realtime/EventSocket.kt ◀─────────┼────────────────────────│ comms/consumers.py + Redis   │
 │ calls/CallScreen.kt ──────▶ LiveKit server   (token from) ─│ comms/calls.py               │
 └───────────────────────────────────┘                        └──────────────────────────────┘
```

- **Normal requests:** a screen calls `graph.api.get(...)` or `post(...)` in `data/Api.kt`. OkHttp sends JSON
  with the sign-in token in the `Authorization` header. On the server, `config/urls.py` sends every
  `/api/v1/` path to an app's `urls.py`, the view checks permissions with `core/access.py`, and a
  `services.py` function does the work inside a database transaction.
- **Live updates:** while the app is open, `realtime/EventSocket.kt` keeps one WebSocket to `/ws/events/`.
  Each user's sockets join a group `user.<id>` (`core/realtime.py`), so the server decides who receives each
  event. Screens reload when an event arrives (`ReloadOn` in `ui/Components.kt`).
- **Calls:** the server makes a short-lived LiveKit token for each invited person (`livekit_token` in
  `comms/calls.py`), and the phone joins the LiveKit room in `calls/CallScreen.kt`.
- **Background jobs:** `python manage.py run_scheduler` sends meeting reminders, marks missed calls, retries
  push and raises overdue hazards.

## 3. Important files

| Topic | Android | Server |
|---|---|---|
| App start and sign-in state | `AppCore.kt` | — |
| Screens and navigation | `ui/Nav.kt` (`Screen`, `Navigator`, `tilesFor`) | — |
| Sign-in | `ui/AuthScreens.kt` | `core/views.py` (`login`, `demo_accounts`), `core/auth.py` |
| Roles and permissions | `data/Session.kt` (`Cap`, `Me`) | `core/access.py` (`ROLE_CAPS`) |
| Database | `data/Local.kt` (Room) | `*/models.py`, `*/migrations/` |
| Offline sending | `sync/Outbox.kt` | idempotency keys in each `services.py` |
| QR and barcodes | `ui/SafetyScreens.kt` (`QrScanner`, `labelBitmap`, `printLabel`, `matchCached`) | `safety/services.py` (`find_equipment`) |
| Photos | `ui/Components.kt` (`rememberTakePhoto`, `rememberPickPhoto`) | `core/files.py`, `core/views.py` (`upload_file`) |
| Inspections and hazards | `ui/SafetyScreens.kt` (`InspectScreen`, `HazardScreen`) | `safety/services.py` (`submit_inspection`, `assign`, `resolve`, `review`) |
| Orders | `ui/OrderScreens.kt` | `orders/services.py` |
| Money | `data/Format.kt` | `core/money.py`, `finance/reports.py` |
| Chat and calls | `ui/ChatScreens.kt`, `calls/CallScreen.kt` | `comms/services.py`, `comms/calls.py` |
| Notifications | `notify/Notify.kt` | `notify/service.py`, `notify/push.py` |
| Excel | `ui/DashboardScreens.kt` | `analytics/excel.py`, `analytics/exports.py` |

## 4. Key ideas to explain

**Roles.** `core/models.py` has `User.is_main_boss`, customers (users linked to a buyer) and `Membership`
rows with a role (`HOLDER`, `SELLER`, `OPERATIONS`) in one business. `ROLE_CAPS` in `core/access.py` turns a
role into capabilities such as `orders.decide` or `safety.inspect`. The server checks these on every request;
the app only uses them to hide tiles (`tilesFor` in `ui/Nav.kt`). Hiding a button is not security; the server
check is.

**Sign-in tokens.** `issue_token` in `core/auth.py` makes a random token starting with `sst_`. The server
stores only its SHA-256 hash, and the expiry (30 days by default) moves forward when it is used. On the phone,
`TokenCipher` in `data/Session.kt` encrypts the token with an AES-GCM key kept in the Android Keystore.

**QR labels.** A label's QR code holds `SAFESTITCH:EQ:<business code>:<equipment code>`, for example
`SAFESTITCH:EQ:ALP:FE-001`. The scanner (`QrScanner`) uses CameraX to get camera frames and ZXing's
`MultiFormatReader` to read QR codes and barcodes; sideways barcodes are turned first (`rotateLuminance`). The
app sends the text to `equipment/lookup/`, and `find_equipment` checks the format, the business and the
person's rights. Offline, the app searches the saved equipment list (`matchCached`). Codes with a colon or more
than 40 characters, such as website links, are refused as "not a SafeStitch equipment label or code".

**Offline.** Each signed-in account has its own Room database on the phone (`ss_<user id>.db`) with three
tables: `outbox` (requests waiting to be sent), `inspection_drafts` and `cache`. `Outbox.enqueue` saves a
request; WorkManager runs `OutboxWorker` when the network is back. Each request has a `clientKey`, so if the
connection drops after the server saved it, sending it again does not save it twice.

**Photos.** The app takes a photo into the account's private folder, makes it upright and at most 1600 px, and
uploads it to `files/`. The server checks the real file type from the first bytes (`sniff` in `core/files.py`)
and stores it in a private folder (`PRIVATE_MEDIA_ROOT`). A photo can be downloaded only through
`files/<id>/` with a permission check.

**Two people deciding at once.** `orders/services.py` locks the order row (`select_for_update`), checks the
revision and records the request key. The second person gets HTTP 409 naming who decided first, and a
repeated tap returns the first result.

**Money.** Money uses Python `Decimal` with 2 places, rounded half up once when stored or reported
(`core/money.py`). Floats are never used for money.

**Notifications.** `notify/service.py` writes the inbox entry in the same transaction as the change, then sends
the live event and (if Firebase is set up) a push. If push fails, the inbox entry is still there.

## 5. Possible viva questions

1. **Why an app and not a WhatsApp group?** A group chat cannot check who may see which business's orders and
   money, cannot keep an inspection checklist with photos offline, cannot stop the person who fixed a hazard
   from approving their own fix, and cannot produce invoices, stock and profit figures.
2. **Where is the database?** The real data is in PostgreSQL on the server. The phone keeps only a small Room
   database for unsent requests, inspection drafts and a cached equipment list (`data/Local.kt`).
3. **How does the app connect to the database?** It never connects directly. The app calls the REST API with
   OkHttp (`data/Api.kt`), and the Django server reads and writes PostgreSQL.
4. **Where is the login code?** `ui/AuthScreens.kt` on the phone; `login` in `core/views.py` and
   `core/auth.py` on the server.
5. **How does role-based access work?** See *Roles* above: `ROLE_CAPS` in `core/access.py`, checked by the
   server on every request.
6. **What happens if a seller opens another business's order?** The server answers 404 (not found), so it does
   not even reveal that the order exists. `backend/tests/test_isolation.py` checks this.
7. **Who creates the QR codes?** A holder or the boss adds equipment in Safety, and the app makes a label with
   *Print label* (`labelBitmap`, `printLabel`).
8. **How does the app know a QR code is ours?** It must start with `SAFESTITCH:EQ:` and have four parts, or be
   a plain equipment code. Anything else gets a clear message.
9. **What if there is no internet during an inspection?** The draft is kept in Room, the finished inspection
   waits in the outbox as *Not sent yet*, and WorkManager sends it when the network is back.
10. **Where are photos stored?** First in the account's private folder on the phone, then on the server in the
    private media folder, readable only through the permission check.
11. **How are hazards closed?** Reported → Assigned → Resolved (with a fix photo for high and critical) →
    Verified by someone with the verify permission who did not fix it (`review` in `safety/services.py`).
12. **What happens when an inspection item fails?** A failed critical item opens a hazard by itself
    (`_hazard_from_item` in `safety/services.py`).
13. **How do real-time messages work?** Django Channels with Redis. The phone keeps one WebSocket; the server
    sends each event only to the right users' groups.
14. **How do video calls work?** LiveKit. The server creates the call, invites people and gives each a token;
    the phone joins the room with the LiveKit Android SDK.
15. **What is Jetpack Compose?** Android's way of writing the UI as Kotlin functions marked `@Composable`. When
    state changes, Compose redraws only what changed.
16. **Why Room and WorkManager?** Room is Android's database library over SQLite; WorkManager runs background
    work that must finish even if the app is closed, such as sending the outbox.
17. **How did you test the app?** 50 server tests (pytest), 31 Android unit tests, an emulator, and a real
    Redmi Note 13 where every role was tested and 17 problems were found and fixed
    ([DEVICE-TEST-REPORT.md](DEVICE-TEST-REPORT.md)).
18. **What was the worst bug?** Silent data loss: reopening a form reused the old request key, so the server
    ignored the new entry while the app said "Recorded". It was fixed in `ui/Nav.kt`: when a screen is left with
    Back, its saved state is removed (`holder.removeState`).
19. **What does not work yet?** Phone push (needs Firebase), calls over mobile data (needs a production LiveKit
    server), calls between two real phones (not tested), and a signed release ([Known_Limitations.md](Known_Limitations.md)).
20. **Why is live location not in the app?** It did not work reliably indoors on a real phone, so I left it out
    instead of showing something that does not work.
21. **How did you use AI?** Claude wrote most of the code from my prompts and tested it with me; ChatGPT helped
    me improve my prompts and understand errors. Everything is in [AI_Declaration.txt](AI_Declaration.txt).
22. **How would you add a new field, for example a buyer's website?** Add it to `BuyerAccount` in
    `backend/crm/models.py`, run `python manage.py makemigrations crm` and `migrate`, return it in
    `account_payload` and accept it in `buyer_detail` (`backend/crm/views.py`), then show and edit it in
    `ui/CrmScreens.kt`.
23. **How would you add a new role permission?** Add a value to `Cap` in `core/access.py`, give it to roles in
    `ROLE_CAPS`, add the same name to `Cap` in `data/Session.kt`, then check it in the view and use it in
    `tilesFor`.

## 6. What I should practise before the viva

- Open each file in section 3 and find the function named there.
- Run the app with `scripts/dev.sh` and walk through the demonstration plan in
  [Video_Presentation_Links.md](Video_Presentation_Links.md).
- Make one small change (for example the wording of a message), rebuild and install it, so I can show that I
  can modify my work.
