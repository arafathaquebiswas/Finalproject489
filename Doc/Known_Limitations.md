# Known limitations

SafeStitch Business 0.9.0 (release candidate) · state on 11 December 2026

This list collects every known limitation from [FINAL-REPORT.md](FINAL-REPORT.md) §3–4,
[DEVICE-TEST-REPORT.md](DEVICE-TEST-REPORT.md) §6 and the development records. Passing tests show what was
checked. They do not show that the app is free of defects.

## 1. Features that were attempted but are not in the final app

| Feature | What happened | Status |
|---|---|---|
| Live location tracking and real-time movement on a map | Built for Campus Navigator (1–5 Dec, P043–P045, P072). It worked on the emulator, but on a real phone the position did not move reliably indoors | **Excluded** |
| Indoor navigation on building blueprints | Built for Campus Navigator in the 50% milestone (P036, P044, P045) | **Excluded** from SafeStitch Business |
| 3D map views | Tried by the student outside the Claude Code conversations; no prompt record | **Excluded**, never worked well enough |
| AI features (Google Gemini) in the earlier app | Removed on purpose (P038) | **Not present**; the app sends no data to any AI service |

## 2. Needs credentials, a server or more devices

| Item | Why it is not done | What is needed |
|---|---|---|
| Phone (system) notifications while the app is closed | No Firebase project | A Firebase project, `android/fcm.local.properties` and a server service-account file ([RELEASE.md](RELEASE.md)) |
| Calls over mobile networks | Only a local LiveKit server exists | A `wss://` LiveKit server with TURN, plus its key and secret |
| Signed release build | The upload key has not been created | Run `scripts/create-upload-key.sh` in the `SafeStitch-Business` folder, then build with `-Psafestitch.apiUrl=https://…` |
| Production server | Only the development server on the Mac exists | An HTTPS domain, PostgreSQL, Redis and the scheduler process ([RELEASE.md](RELEASE.md) §2) |

## 3. Not tested on a physical phone

These passed automated tests (or were never exercised), but were **not** tried on the phone:

- calls with two real phones, voice calls, and calls started from a chat (a phone-to-emulator video call over
  Wi-Fi did pass);
- stock goods receipts, material issues, supplier bills and supplier payments;
- production returns, sales returns and credit notes;
- buyer invoices and statements as seen by the customer;
- password changes, password resets, staff role changes and adding a business;
- *Choose photo* from the gallery;
- returning a hazard fix as "not fixed";
- the demo accounts `dev.seller.a2`, `dev.seller.b` and `dev.buyer.both`.

## 4. Known issues in the current build

- **Slow first offline lookup:** on mobile data, when the server is reachable only on the office Wi-Fi, the
  first equipment lookup waits for the 15-second connection timeout (about 20 s in all) before it uses the
  saved list.
- **Floating buttons and automation:** *Report hazard*, *New buyer*, *Expense*, *Payment received* and
  *Capital or loan* are not visible to Android's automation tools. They work when tapped. They should be checked
  with TalkBack.
- **Home scroll position:** once, the Main Boss home opened part-way down its tiles.
- **Safety tab row:** on a 1080 × 2400 screen the fourth tab is partly cut off. The row scrolls sideways.
- **Print paper size:** the print screen starts on Letter; A4 has to be chosen.
- **Meetings *Upcoming* list:** it shows every meeting from yesterday on, including cancelled, declined and
  completed ones (each with its status).
- **Excel chart total:** written as 67,600.5, without the second decimal.

## 5. Missing features and design limits

- **Groups:** there are no automatic *All Staff* or *All Sellers* groups and no "select by role" option;
  members are added one by one. A group covers one business only. Members can leave, but nobody can remove a
  member (P115).
- **Group video:** everyone's audio is heard, but the screen shows only one other person's camera.
- **Roles:** there is no "change role" button; a role is removed and the new one added.
- **Company:** one company per server. Businesses can be added in the app but not renamed or deactivated there.
- **Money:** VAT and other taxes are not modelled. There is one currency per company.
- **Excel posting:** spreadsheet rows can be posted as operating expenses only
  ([BUSINESS-RULES.md](BUSINESS-RULES.md) §8).
- **Demo data:** the `[DEV SEED]` demo company is for development only. The seed refuses to run unless debug
  is on.
- **APK file:** the debug APK (103.9 MB) is not in Git because it is larger than GitHub's 100 MB file limit.
  Build it with `./gradlew :app:assembleDebug`.
