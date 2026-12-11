# SafeStitch business rules and assumptions

This page records the rules the server enforces and the assumptions made where the brief
left a choice open. The code points here: `backend/core/money.py`, `backend/finance/reports.py`,
`backend/sales/services.py`, `backend/production/services.py`.

## 1. Company, businesses and people

- One server holds one company. First-run setup (`POST /api/v1/setup/`, or the first screen of
  the app on an empty server) creates the company and its single Main Boss, and works only once.
- The company owns several garment businesses. Every business record (order, stock movement,
  invoice, cash entry, message thread, call, hazard, inspection, file) carries its business.
- Defaults are set per company: currency **BDT**, time zone **Asia/Dhaka**. Times are stored in UTC
  and shown in the company's zone, and "today" (due dates, overdue, periods) uses that zone.
- Roles are given per business through a membership:

  | Role | What it covers |
  |---|---|
  | Main Boss | Everything in every business of the company, and the consolidated view. |
  | Business Holder | Everything in the businesses they hold, including staff, finance and selling. A person can hold several businesses. |
  | Seller | Catalogue, buyers, meetings, order decisions, invoices and payments, sales figures, Excel sheets, team chat, hazard reports. Can serve several businesses. |
  | Operations Staff | Stock, goods receipts and material issues, production, team chat, inspections, hazard reports. |
  | Customer | A login for a buyer organisation. One buyer can buy from several businesses of the company and sees only its own orders, invoices, meetings and messages. |

- Two extra permissions can be given to a staff member in one business: **may verify hazard fixes**
  and **may post spreadsheet rows to the accounts**.
- Access is checked on the server for every request, download, export, chat and call. A record
  in a business the person cannot see answers **404 Not found** (its existence is not revealed).
  A missing permission inside a visible business answers **403**. Removing a membership takes effect
  on the next request.
- The people directory (who can be added to a chat, assigned a hazard and so on) lists only
  people of the business in question.

## 2. Money and quantities

- Money is a decimal with 2 places (taka and paisa). Floats are never used for money.
- Each money result is rounded **once, half up**, where it is stored or reported. Intermediate values,
  such as cost per piece, keep full precision.
- One currency per company. There is no currency conversion.
- **Assumption:** VAT and other taxes are not modelled. Prices are the agreed prices, and tax
  is handled outside the app.
- Stock items are counted in exactly one unit: **metres (M)**, **kilograms (KG)** or **pieces (PCS)**.
  A purchase, receipt or issue in another unit is refused with a message naming both units, and quantities
  in different units are never added together. Quantities keep 3 decimal places.

## 3. Orders and decisions

- Orders are placed from a customer account: style, colour, size, quantity and price per line, and a
  delivery date that is not in the past. A new order waits for the seller.
- A seller can **confirm**, **reject**, or **propose different terms** (a new revision). A proposal waits
  for the buyer, who agrees, declines or counters. The seller can only confirm terms that the buyer agreed to.
- Concurrency: each decision locks the order row and must name the current revision. If two
  sellers decide at the same moment, exactly one decision is stored, and the other person sees
  **409 Conflict** naming who decided first. A repeated tap that sends the same idempotency key returns the first
  result and stores nothing new. An order sent twice with the same client reference is stored once.

## 4. Purchasing, stock and production

- A supplier bill records what is owed. A goods receipt adds stock at its cost. A supplier payment
  is cash and is not a cost.
- Stock value uses the **weighted average receipt cost** of each item.
- A confirmed order becomes one production job with a line per style, colour and size. Each stage
  (cutting → sewing → finishing → packing) can record at most what the previous stage produced.
  Cutting can record at most the ordered quantity.
- Packing adds finished pieces. A dispatch takes them out and a return puts them back.
  - Pieces available to dispatch = packed − (dispatched − returned).
  - **Pieces still to deliver = ordered − (dispatched − returned).**
- Partial deliveries are normal. A dispatch sent twice with the same client reference is recorded once.

## 5. Sales, invoices and collections

- Quantities reconcile: ordered ≥ delivered (dispatched − returned) ≥ invoiced − credited.
  An invoice can only bill pieces that were delivered and not yet billed.
- Figures:
  - units sold = pieces invoiced − pieces credited
  - net sales = invoice totals − credit notes
  - cash collected = customer payments received
  - receivables = invoice totals − credit notes − payments applied
  - advances = payments received but not yet applied to an invoice

## 6. Costing method (profit)

- Order cost = materials issued to its job (at weighted average receipt cost) + direct production
  costs recorded against the order.
- Cost per piece = order cost ÷ confirmed order quantity.
- Cost of sales for a period = cost per piece × net pieces invoiced in the period, rounded once per order.
- Gross profit = net sales − cost of sales. Operating profit = gross profit − operating expenses.
- **Missing cost is not zero.** If any order sold in the period has no cost recorded, gross and operating
  profit are shown as *Not available* and the orders without costs are listed by number.
- Capital contributions, withdrawals, loans and loan repayments are financing. They change cash and
  capital but never profit.

### Worked example (automated test `backend/tests/test_worked_example.py`)

1,000 polos at BDT 450 are ordered. 600 are delivered and invoiced, and BDT 170,000 is collected. Fabric costs 300,000 and
direct costs 50,000 (cost per piece 350). Rent is 20,000. The owner contributes 500,000.

| Figure | Result |
|---|---|
| Order value | BDT 450,000.00 |
| Net sales (600 × 450) | BDT 270,000.00 |
| Receivables | BDT 100,000.00 |
| Cost of sales (600 × 350) | BDT 210,000.00 |
| Gross profit | BDT 60,000.00 |
| Operating profit | BDT 40,000.00 |
| Pieces still to deliver | 400 |
| Capital balance | BDT 500,000.00 (profit unchanged by it) |
| Cash | BDT 300,000.00 |

The dashboard, the records behind each figure and the Excel export show the same numbers.

## 7. Dashboards

- The Main Boss sees a consolidated view of every business, with a drill-down to each business and to the
  records behind each figure. A holder sees their businesses. A seller sees the sales figures of theirs.
- Every dashboard shows when its figures were calculated ("Figures as of …").
- A missing figure is shown as *Not available*, never as 0. A real zero is shown as BDT 0.00.

## 8. Excel

- Only `.xlsx` is accepted (up to 15 MB, 20,000 rows, 60 columns). The archive is size-checked
  before it is opened, and XML is parsed safely.
- Formulas are untrusted: they are never evaluated. The value Excel saved is used; a formula
  with no saved value is a row error. Formula text is not stored.
- After upload, the person chooses the sheet and the header row, maps columns, and sees a preview with row errors.
  A cell whose type does not match its column is an error, not a silent zero.
- Graphs drawn from a sheet are analysis only and never change the official figures.
- **Posting** rows into the accounts needs the "post spreadsheet rows" permission (holders and the Main
  Boss have it). **Assumption:** posting creates operating expenses only. Orders, invoices and stock are
  entered through their own screens, where their checks apply. Each posted row gets a stable id, and each
  posting is kept in the import history.
- A renamed copy of a file that was already uploaded is recognised by its content. Posting it again
  adds nothing.
- Exports are real `.xlsx` files: numbers as numbers, dates as dates. Text that Excel could treat
  as a formula is written as plain text. The Main Boss's workbook has one sheet per business plus a consolidated sheet.

## 9. Messages, calls and notifications

- Buyer conversations link a buyer's logins with the business's sales staff. Team chats are for staff only.
- Every message carries the phone's own id. Text written offline is shown as *Waiting to send* and
  survives an app restart. When the phone is back online it is sent, and it is stored once however many
  times it is resent.
- Calls (voice or video) use LiveKit. Only invited people of that conversation get a room token.
  An unanswered call becomes *Missed* after 45 seconds (`CALL_RING_SECONDS`).
- Notifications are stored in the inbox first, in the same transaction as the event. Live updates
  and push messages follow. A push failure never removes the inbox entry, and publishing the same event
  twice adds nothing. Push (Firebase Cloud Messaging) is optional. Without it, the inbox and live updates still work.

## 10. Safety

- Equipment (fire or electrical) has a code and a QR label: `SAFESTITCH:EQ:<business code>:<equipment code>`.
  A label from another business is refused.
- An inspection uses the current checklist, and the **checklist version is recorded** with it. Every
  item is answered Pass, Fail or Not applicable, and a Fail needs a note or a photo. A failed *critical* item
  opens a critical hazard automatically.
- Inspections are saved on the phone after every answer and can be finished and submitted without a
  connection. The phone's own id makes repeated submissions one inspection. The time the inspection was
  done is kept separately from the time the server received it.
- Hazards move **Reported → Assigned → Resolved → Verified**. A high or critical hazard needs a photo
  of the fix. A fix is verified by someone **other than the person who resolved it**, who has the verify permission.
  Otherwise it is returned to Assigned with a reason. Every step is kept with its time, person and evidence.
- **Overdue** = past its due date and not yet resolved. The *critical* view lists open critical hazards.

## 11. Records, privacy and shared phones

- Important actions write an audit event (who, what, when, which business), which holders and the Main
  Boss can read.
- Uploaded files are private. They are stored per business and only served after the same permission
  check as the record they belong to.
- On the phone, drafts and unsent items are kept per account. On a shared phone, *Sign out and remove
  my data from this phone* deletes them for that account.

## 12. Development environment note

- With redis-py 8, a channel-layer socket timeout equal to its 5-second blocking read dropped idle WebSockets.
  The server sets a 30-second socket timeout (`REDIS_CHANNEL_HOST` in `backend/config/settings.py`),
  and `backend/tests/test_realtime_redis.py` checks this against a real Redis.
