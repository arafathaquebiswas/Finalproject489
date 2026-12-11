# SafeStitch Business: physical phone test report (11 December 2026)

**Phone:** Xiaomi Redmi Note 13 (23129RAA4G), Android 15 (HyperOS), 1080 × 2400 screen, connected by USB.
**App:** debug build 0.9.0 (`com.safestitch.business.debug`), reinstalled on the phone after each fix.
**Server:** the development server on the Mac, reached by the phone over Wi-Fi, with the `[DEV SEED]` demo data.

Every result marked **Passed** was seen on this phone: the app was driven over USB, and the result was
checked on the phone's screen and in the server's records. Nothing here comes from an emulator or from
simulated results. **Not tested** means it was not tried on the phone in this session.

For QR codes and barcodes, the phone's back camera was pointed at the Mac screen, which showed real QR
codes and barcodes. These included the app's own label, unknown and damaged codes, and a website link.

## 1. Demo sign-in

- The sign-in page lists all 11 demo accounts with role, businesses, username and password. Tapping an
  account signs in with it.
- The list appears only in debug builds, and only when the server runs with `DJANGO_DEBUG` and
  `DEMO_LOGIN` on. It shows only accounts labelled `[DEV SEED]`. Real accounts and release builds never show it.

| Account | Sign in by tapping | Sign out | Home shows only its role's tiles |
|---|---|---|---|
| dev.boss (Main Boss) | Passed | Passed | Passed (17 screens, all businesses) |
| dev.holder.a (Business Holder + Seller, ALP) | Passed | Passed | Passed |
| dev.holder.b (Business Holder, BRV) | Passed | Passed | Passed |
| dev.seller.a1 (Seller, ALP) | Passed | Passed | Passed (no Stock, Cashbook or Staff) |
| dev.ops.a (Operations Staff, ALP) | Passed | Passed | Passed (Production, Stock, Messages, Inbox, Safety) |
| dev.ops.b (Operations Staff, BRV) | Passed | Passed | Passed |
| dev.safety.a (Operations Staff, ALP, verifies fixes) | Passed | Passed | Passed |
| dev.buyer.a (Customer) | Passed | Passed | Passed (no staff tools, no Safety) |
| dev.seller.a2, dev.seller.b, dev.buyer.both | Not tested | Not tested | Not tested (same role screens as the accounts above) |

## 2. Results by role

### Main Boss (dev.boss)
| Feature | Result | Notes |
|---|---|---|
| Every home screen opens: dashboard, orders, buyers, meetings, catalogue, production, stock, invoices, cashbook, Excel sheets, messages, inbox, safety, staff, businesses, audit log | Passed | 17 screens, no errors, no crash |
| Scan the BRV FE-001 label | Passed | Opened the BRV fire checklist |
| Finish an inspection with Wi-Fi off | Passed | Shown as *Not sent yet (1)*; the server received nothing |
| Turn Wi-Fi back on | Passed | Sent by itself about 25 s later; *Nothing waiting to be sent* |
| Force-stop and reopen the app | Passed | Still signed in; the inspection is listed |
| Add a business | Not tested | |

### Business Holder (dev.holder.a, dev.holder.b)
| Feature | Result | Notes |
|---|---|---|
| Every home screen opens (holder.a) | Passed | 16 screens, no errors |
| holder.b scans an ALP label | Passed | Refused: "No equipment with this code in your businesses." |
| holder.b scans a BRV label | Passed | Opened the checklist |
| Assign hazard ALP-HZ-00003 to ops.a with a due date | Passed | |
| Invoice the dispatched order (ALP-INV-00001, BDT 66,000) | Passed | |
| Record a BDT 30,000 payment against the invoice | Passed | |
| Export invoices to Excel | Passed | The server built the .xlsx and the share sheet opened (cancelled) |
| Cashbook: owner contribution and loan | Passed after a fix | See problem 4 |
| Cashbook: reverse an entry (records are never deleted) | Passed | Balances returned to 0 and both lines stay visible |
| Expense paid in cash | Passed | Cash and operating profit changed correctly |
| Staff & roles: open a person and see the role options | Passed | Nothing was changed |
| Excel sheets: upload, read, post expenses, chart, duplicate upload, delete | Passed after a fix | See section 4 and problem 13 |
| Invited to a seller's meeting: answer *Can't attend*, which tells the organiser | Passed after a fix | See problem 15 |
| Credit notes; staff role changes; password reset | Not tested | |

### Seller (dev.seller.a1)
| Feature | Result | Notes |
|---|---|---|
| Every home screen opens | Passed | 12 screens, no errors |
| Confirm the customer's order | Passed | Production job ALP-JOB-00001 was created and the holder was notified |
| Create a buyer, change its status, add a note | Passed | |
| Send a message to a buyer | Passed | |
| Safety shows no *Inspect* tab | Passed | |
| Book a meeting with the buyer and invite Holder A | Passed | A first try at 10:00 was refused as a clash, naming the other meeting |
| Accept and decline buyers' meeting requests | Passed | Declining asks for a reason, which the buyer sees |
| Accept a clashing request with *Accept anyway* | Passed | The clashing meeting is listed first |
| Change a meeting's time: clash, *Move anyway*, free time, same time | Passed after fixes | See problems 16 and 17 |
| Join the meeting's video call; mute, camera off and on, hang up | Passed (one person) | The buyer got *Incoming* and then *Missed video call*. A two-person call needs a second phone |
| Record the outcome and next step | Passed | Saved as a note on the buyer's page |
| Cancel a meeting with a reason | Passed | |
| Voice calls and calls from a chat | Not tested | |

### Operations Staff (dev.ops.a, dev.ops.b, dev.safety.a)
| Feature | Result | Notes |
|---|---|---|
| Report a hazard with a camera photo | Passed | ALP-HZ-00003 saved with a real 1200×1600 JPEG |
| Production: cutting, sewing, finishing, packing of 300 pieces | Passed | The server refused packing more than finishing, with a clear message |
| Dispatch 300 pieces | Passed | |
| Resolve the assigned hazard with a camera photo | Passed | |
| safety.a verifies and closes the fix | Passed | Full flow: report → assign → resolve → verify |
| Inspection with a failed item and a photo | Passed | A failed critical item opened critical hazard ALP-HZ-00002 by itself |
| ops.b scans a plain *FE-001* barcode | Passed | Opened BRV's own FE-001, not ALP's |
| safety.a scans EP-001 | Passed | Opened the electrical checklist |
| Unfinished inspections kept after a crash, sign-out, update and restart | Passed | |
| Stock goods receipts, material issues, supplier bills; returning a fix as not fixed | Not tested | |

### Customer (dev.buyer.a)
| Feature | Result | Notes |
|---|---|---|
| Every home screen opens | Passed | 6 screens, no errors |
| Place an order (ALP-ORD-00001, 300 T-shirts) | Passed | |
| Request a meeting with a chosen seller | Passed | Shown as *Requested*; the seller was notified |
| Answer a booked meeting (*I'll attend*) | Passed after a fix | See problem 15 |
| *Change time* no longer offered; a note says how to ask for another time | Passed after a fix | See problem 14 |
| Cancel a meeting with a reason | Passed | The seller was notified |
| Inbox: new meeting, confirmed, time changes, cancelled, declined with the reason, incoming and missed calls | Passed | |
| Invoice and statement after the seller's invoice | Not tested | |

## 3. QR codes, barcodes and camera

| Test | Result |
|---|---|
| ALP FE-001 label, ALP EP-001 label | Passed: opened the right checklist |
| Label of another business (BRV seen by an ALP inspector) | Passed: refused |
| Unknown code (FE-999) | Passed: "No equipment with this code in your businesses." |
| Broken SafeStitch label (`SAFESTITCH:EQ:FE-001`) | Passed: "This QR code is not a SafeStitch equipment label." |
| Website-link QR | Passed after a fix: "This is not a SafeStitch equipment label or code." |
| Lightly damaged QR | Passed: read correctly |
| Heavily damaged QR | Passed: not read, no wrong equipment opened |
| Code 128 and Code 39 barcodes | Passed after a fix (barcodes were not read before) |
| EAN-13 product barcode | Passed: "No equipment…" |
| The app's own label, shown on screen and scanned | Passed: the QR decodes to `SAFESTITCH:EQ:ALP:FE-001` and opens FE-001 |
| Print label | Passed after a fix: saved as a PDF on the phone; its QR decodes correctly and it shows the code and name |
| Scanning offline from the saved equipment list | Passed (QR, Code 128, unknown code) |
| Camera permission allowed, refused, refused for good | Passed after fixes (problems 1–3) |
| Typical scan time | 5–7 seconds from tapping *Scan* to the checklist |

## 4. Excel sheets, meetings and notifications (tested later the same day)

To act as a second person while the phone showed another account, a script on the Mac signed in
through the same demo sign-in list and sent the request. The phone showed what arrived.

**Excel sheets (dev.holder.a)**, using a 6-row test spreadsheet copied to the phone's Downloads folder
(deleted after the test):

| Test | Result |
|---|---|
| Upload the file from the phone | Passed: preview shown |
| Choose the sheet and read it | Passed: dates, amounts and text recognised |
| Match columns (date, amount, category, description, reference) and post as expenses | Passed: 4 rows posted, BDT 67,600.50. Row 6 refused: "missing or invalid amount" |
| Post the same sheet again | Passed: "Nothing was posted again" |
| Chart by category | Passed: "Used 4 rows; left out 1" |
| Import history and the expenses in the accounts | Passed: one batch, 4 expenses, BDT 67,600.50 |
| Upload the same file again | Passed: "This file was uploaded before". The new copy was opened and deleted |
| Delete a sheet whose rows were posted | Passed after a fix: no longer offered (problem 13) |

**Meetings** (results by role are in section 2):

| Test | Result |
|---|---|
| Seller books; customer requests; seller accepts or declines | Passed |
| Clash check when booking, accepting and changing the time, with *… anyway* to go ahead | Passed |
| Invited people answer *I'll attend* or *Can't attend*; the organiser is notified | Passed after a fix (problem 15) |
| Who may change the time (seller side only) | Passed after a fix (problem 14) |
| Change time keeps the meeting's length | Passed after a fix (problem 17): a 45-minute meeting opens with *45 min* chosen |
| Complete with an outcome; it is saved on the buyer's page | Passed |
| Cancel by seller and by customer, with a reason | Passed |
| Video call from a meeting | Passed for one person. A two-person call was not tried here; an earlier phone-to-emulator video call passed (FINAL-REPORT, row 8) |

**Notifications:**

| Test | Result |
|---|---|
| Live alert while the app is open | Passed: on the seller's home, *Meeting request from Lumen Retail* appeared within a second of the buyer's request, and the Inbox count went up |
| Inbox entries open the right meeting | Passed |
| Notification settings: turn *Meetings → Show in the inbox* off | Passed: the next meeting request gave no alert and no Inbox entry |
| Turn it back on | Passed: meeting alerts came back, including the one sent while it was off |
| Phone (system) notifications when the app is closed | **Not tested: needs a Firebase project.** The settings page says so: "Phone push is not set up on this server build" |

## 5. Problems found and fixed

Each fix was built, reinstalled on the phone and retested there unless the last column says otherwise.

| # | Problem | Fix | Retest on the phone |
|---|---|---|---|
| 1 | **Crash:** with the camera permission refused, *Add photo* or *Take photo* closed the app | The app asks for the permission first. If it is refused, a message offers *Choose photo* or a *Settings* button | Passed: no crash. *Settings* opened the app's page and the camera was allowed there |
| 2 | After the camera was refused for good, there was no way back to it from the scanner | *Allow the camera in Settings* button under *Scan* | Passed |
| 3 | Back from that Settings page went into other Settings pages | Settings opens inside the app's own task | Passed: one Back returns to Safety |
| 4 | **Data loss:** opening a form again (cash entry, expense, order, payment, hazard report and 11 other forms) brought back the last entry's duplicate-protection key, so the server treated the new entry as a repeat and **silently saved nothing**, while the app said "Recorded" | A screen left with Back now forgets what it saved | Passed: two cash entries in a row were both saved, and the form opens empty |
| 5 | Barcodes were not read, only QR codes | The scanner reads QR, Data Matrix, Code 128/39/93, EAN-13/8, UPC-A and ITF, also when held sideways. 4 unit tests added | Passed |
| 6 | A website QR code got "No equipment with this code" | Server and offline check: "This is not a SafeStitch equipment label or code." Server and app tests added | Passed online. The offline path is covered by a unit test only |
| 7 | The old scan error stayed on screen during a new scan | Cleared when *Scan* is tapped | Passed |
| 8 | The label said "Print this" but there was no way to print | *Print label* button: the phone's print screen, which can also save a PDF | Passed |
| 9 | Labels squeezed into single letters ("Rep / orte / d by") next to long values | Long values now wrap on the right | Passed |
| 10 | "1 open hazards", "Show history (1 revisions)", "1 rows" | Singular for one | "1 open hazard" passed. The others are checked by a unit test |
| 11 | Sellers saw an *Inspections* tab that was always empty for them | Shown only to people who can view or do inspections | In the installed build; not rechecked as a seller |
| 12 | Demo list showed "Main Boss · Main Boss" and an unclear scope for two roles | Clearer titles and scope | Passed |
| 13 | After rows were posted, the sheet page still offered *Delete this sheet* and said "Nothing was posted from it". The server refused the delete | *Delete* is hidden once rows are posted, and the page says the sheet is kept as the import record | Passed |
| 14 | Customers were offered *Change time*, which always failed with "Only the seller can reschedule" | *Change time* is shown only to the seller side. Customers see a note: message the seller, or cancel and send a new request | Passed |
| 15 | Invited people (colleagues and the buyer) stayed *Pending* for good: there was no way to answer | New *I'll attend* / *Can't attend* buttons on booked meetings. The answer can be changed, and the organiser is notified once per answer. A server test was added | Passed for the buyer and Holder A; the seller got both alerts |
| 16 | Saving *Change time* without changing it told everyone "Meeting moved to a new time" | The server refuses a time equal to the current one: "This is already the meeting's time." | Passed |
| 17 | A refused time change (clash, past time) closed the form; it did not say who was busy or offer *Move anyway*; and the length went back to 1 hour | The form stays open with the clashing meeting and *Move anyway*, and it keeps the meeting's length. 2 unit tests added | Passed |

One wrong cash entry came from the test script, not the app: it once typed a description into the lender
field. The entry was reversed in the app, and that also tested reversals.

## 6. Remaining issues

- **Slow first offline lookup.** On mobile data with the server on the office Wi-Fi only, the first lookup
  waits for the 15-second connection timeout (about 20 s in all) before using the saved list.
  Later lookups are quick.
- **Floating buttons and automation.** *Report hazard*, *New buyer*, *Expense*, *Payment received* and
  *Capital or loan* do not appear to Android's automation tools, so they were tapped by screen position.
  They work. Check them with TalkBack before go-live.
- **Home scroll position.** Once, the Main Boss home opened part-way down its tiles. It did not happen again.
- **Sideways tab row.** On this screen the fourth Safety tab is partly cut off. The row scrolls sideways, and
  tapping the cut-off tab works.
- **Print paper size.** The print screen starts on Letter; choose A4 there.
- **Meetings *Upcoming* list.** It shows every meeting from yesterday on, including cancelled, declined
  and completed ones, each with its status.
- **Chart total.** The Excel chart writes the total as 67,600.5, without the second decimal.
- **Not tested on the phone:**
  - phone (system) notifications while the app is closed: they need a Firebase project (see
    `docs/RELEASE.md`). Without it, alerts arrive only while the app is open;
  - calls with two people (needs a second phone), voice calls, and calls from a chat;
  - stock receipts, supplier bills, returns and credit notes;
  - password changes and adding a business;
  - *Choose photo* (skipped so that no gallery photos were uploaded);
  - the three demo accounts listed in section 1.

## 7. Automated tests after the fixes

- Server: **50 passed**: 43 before, plus 5 for demo sign-in, 1 for non-SafeStitch codes and 1 for meeting
  answers and time changes.
- App unit tests: **31 passed**: 23 before, plus scanner, code-check, wording and meeting-button tests.

## 8. Test data left in the development database

All of it is `[DEV SEED]` demo data on the Mac:
- order ALP-ORD-00001, its production job, dispatch, invoice ALP-INV-00001 and a BDT 30,000 payment;
- four cash entries, one of them a reversal, and one expense;
- buyer *Phone Test Traders [DEV SEED]*;
- hazards ALP-HZ-00002 (open, critical) and ALP-HZ-00003 (closed);
- several inspections, and one chat message;
- one Excel sheet and its import batch: 4 expenses totalling BDT 67,600.50;
- meetings: *Polo samples review* (completed, with a buyer note), *Price talk for March order* and *Quick
  colour check* (cancelled), *Factory visit* and *Settings check* (declined); one meeting video call.

The seed only runs on an empty database, so a clean start means emptying the development database first.
