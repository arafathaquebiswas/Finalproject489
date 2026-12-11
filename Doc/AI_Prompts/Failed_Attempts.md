# Failed attempts and how each problem developed

This file follows my biggest problems from the first prompt to the final result. The prompt numbers
(P001, P002, …) point to the full text in [../AI_Prompts_Complete.md](../AI_Prompts_Complete.md).
"Claude's answer" is a short summary of what Claude replied or did, taken from the conversation records.
Where a step happened outside the records, I say so.

Phases 1–4 were the earlier SafeStitch inspection app, Campus Navigator and my 50% milestone. Phase 5 is
the final SafeStitch Business app in this repository.

---

## 1. QR code scanning did not work (30 Nov) and barcodes were not read (11 Dec)

**Initial prompt: P014 (30 Nov, 20:51).** "run my full project i see some of not working in my ph. like qr
not working also use not define like admin , garmence employeer, security user base not currently …"

**Claude's answer:** it asked me what a garment employee should be able to do (my answer is P015), added
the roles, ran the unit tests and built a new APK.

**What did not work:** the QR scanner still did not work for me, on my phone or on my laptop.

**Second prompt: P018 (30 Nov, 22:11).** "what happend why my qr code scenear not work mobile ?or laptop"

**Result of the second attempt:** Claude tested the scanner with a real QR code and said the scanner code
worked. On my laptop the reason was the emulator: its camera is fake (a cartoon 3D living room or a test
pattern), so a QR code I hold up never reaches the app. It explained how to test on a real phone instead.

**Further prompts:**
- P019: "use the qr code and cheack work or not i think not work random qr not dected not give any
  answer also". The record has no final reply for this turn.
- P029: how does the app know if a QR code is ours or random? Claude explained that SafeStitch labels
  start with a company prefix, and other codes (web links, Wi-Fi codes, contacts) get a clear message.
- P030 and P031: who creates the QR codes? (The admin registers the equipment and prints the labels.)

**Remaining problems (found when I tested the final app on my phone on 11 Dec, after prompt P109):**
- Barcodes were not read at all, only QR codes.
- A website QR code got the wrong message ("No equipment with this code").
- The old scan error stayed on screen during a new scan.
- The label said "Print this", but there was no way to print it.

**Final status: fixed and tested on my phone.** The scanner now reads QR, Data Matrix, Code 128/39/93,
EAN-13/8, UPC-A and ITF, also when the phone is held sideways. Website QR codes get "This is not a
SafeStitch equipment label or code." A *Print label* button was added. Unknown, damaged and foreign codes
were tested with the phone's real camera (see [../DEVICE-TEST-REPORT.md](../DEVICE-TEST-REPORT.md),
section 3). One limitation remains: on mobile data, the first offline lookup waits about 20 seconds before
it uses the saved list.

My own account: QR and barcode problems took me almost a full week in total.

---

## 2. Camera permission and a camera crash (11 Dec)

**Initial prompt: P109 (11 Dec, 10:20).** My prompt asked Claude to test "camera, photo upload and
permissions" on my phone and to fix any problems.

**What did not work:** with the camera permission refused, tapping *Add photo* or *Take photo* closed the
app (a crash).

**Claude's fix and second test:** the app now asks for the permission first. If it is refused, a message
offers *Choose photo* or a *Settings* button. This worked on my phone, but then two more problems appeared:
- after the permission was refused for good, the scanner had no way back to the camera;
- pressing Back from that Settings page went into other Settings pages instead of the app.

**Further fixes:** an *Allow the camera in Settings* button, and Settings now opens inside the app's own
task. My answers P110–P112 were given during this testing (pointing the phone at the test page, and the
camera dialogs I tapped).

**Final status: fixed and tested on my phone** (problems 1–3 in the device test report).

---

## 3. Live location and indoor navigation (1–5 Dec, Campus Navigator)

**Initial prompt: P036 (1 Dec, 18:03).** A detailed description of three user types: a normal user without
login, an institution administrator who uploads blueprints, and a head admin. Normal users navigate with
the blueprints and report problems with photos.

**Claude's answer:** it built the Campus Navigator features around this.

**What did not work:** I could not see my live movement near the fire exit.

**Second prompt: P043 (1 Dec, 20:46).** "i can't find live movemenet neat the fir exit". Claude started
checking the emulator screen and the location data, but the record ends there.

**Third and fourth prompts with more explanation:**
- P044: "admin provide this type of layout fire exit or emargency exit flor wise … when open app live
  show where is currently he is near fire exit".
- P045: "but not show near the exit point not show the derection like google show … if miss any road
  then automatic show what is the next way".
- Claude added turn-by-turn instructions, arrival and rerouting logic with unit tests.

**Fifth prompt: P072 (5 Dec, 15:05).** "… i see the live location arrow fix point move 360 degree but not
go forword and back word". In P073 I answered that this happened **on my real phone**.

**Result:** Claude explained that the dot moves only when the phone's GPS position changes or when step
counting is on; turning the phone only turns the arrow. It changed the app so the dot moves forward and
back as you walk, and confirmed this **on the emulator** (17 service tests and 19 app tests passed).

**Remaining problems:** I could not confirm reliable live movement indoors on my real phone. Indoor GPS is
weak, and the position depends on step counting.

**3D map views:** I also tried 3D map views myself, outside these Claude Code conversations, so there is no
prompt record for it. I could not make it work well enough.

**Final status: not included in the final project.** Campus Navigator was part of my 50% milestone, but
live location tracking, real-time movement on maps, indoor navigation and 3D views are **not** in
SafeStitch Business, because I could not make them work reliably on a real phone.

---

## 4. API and backend connectivity

- **Campus Navigator (5 Dec):** staff features did not show because the campus service was not running
  (Claude's question in P073).
- **Wrong demo password (5 Dec):** in P085 I reported "wrong password". I had typed the label
  `demo.admin.password=` as part of the password; only the text after `=` is the password.
- **Server script error (11 Dec):** in P105 I pasted the output of `scripts/dev.sh`. The server started,
  but stopping it with Ctrl+C gave an error. Claude fixed the script and tested the fix.
- **Live updates dropped (final app):** idle WebSocket connections were closed every few seconds by a
  Redis client timeout. Claude found and fixed it, with a regression test (see
  [../FINAL-REPORT.md](../FINAL-REPORT.md)).
- **Phone over Wi-Fi:** the phone reaches the server on my Mac only when the Mac's address is set in the
  app's server settings and in the server's allowed hosts. This is in the installation guide.

**Status:** works on my local Wi-Fi. A real HTTPS production server is not set up yet.

---

## 5. Offline saving and synchronisation

- **5 Dec (50% milestone), P076:** I asked Claude to fix a known bug where a different user could continue
  someone else's unfinished inspection on the same phone. It was fixed, with a regression test.
- **11 Dec (final app):** phone testing found a serious bug. When a form was opened again (cash entry,
  expense, order, payment, hazard report and 11 other forms), it reused the last entry's duplicate-protection
  key. The server treated the new entry as a repeat and **silently saved nothing**, while the app said
  "Recorded". Claude fixed the app's navigation so a closed screen forgets its saved state. The retest on my
  phone saved two cash entries in a row.
- **Offline inspection:** with Wi-Fi off, a finished inspection waited as *Not sent yet (1)* and was sent
  by itself about 25 seconds after Wi-Fi came back. Tested on my phone.

**Status:** inspections, the chat outbox and the saved equipment list work offline. The first offline lookup
on mobile data is slow (about 20 seconds).

---

## 6. Emulator problems

- The emulator's camera is fake, so QR codes could not be tested there (P018).
- An emulator shut down by itself during testing (the reply to P017).
- My MacBook had very little free storage (about 4 GB on 11 Dec), and a second emulator could not start
  because there was not enough space.
- My own account: my MacBook sometimes froze, crashed or became completely unresponsive while building
  the app and running the emulator.

**Status:** I moved the camera, scanning and photo tests to my physical phone.

---

## 7. Problems that only appeared on my physical phone

- QR codes did not work on my phone on 30 Nov (P014).
- Live location moved on the emulator but not properly on my phone (P072).
- On 11 Dec, testing on my Redmi Note 13 (P108, P109, P118) found **17 problems** that the automated tests
  and the emulator had not shown. Examples: the camera crash, barcodes not read, the silent data loss, a
  delete option offered for an Excel sheet that could not be deleted, buyers offered a *Change time*
  button that always failed, and meeting invitees who had no way to answer. All 17 were fixed, rebuilt,
  reinstalled and retested (see [../DEVICE-TEST-REPORT.md](../DEVICE-TEST-REPORT.md), section 5).

---

## 8. Build, APK and signing problems

- **P007 (15 Nov):** "Keystore file … debug.keystore not found". Fixed: debug builds use the standard
  Android debug key.
- **Release shrinking (final app):** the R8 step failed because of a class that LiveKit's WebRTC references
  but does not ship. Fixed with one `-dontwarn` rule.
- **P102 and P103 (11 Dec):** the upload-key script gave "permission denied", and the release build stopped
  with "Release signing is not set up". **Not finished:** I still need to create my upload key before a
  signed release.

---

## 9. AI co-author shown on GitHub (5 Dec)

**P079:** GitHub showed Claude next to my name on my 50% milestone repository. I asked Claude to
investigate without rewriting history. The reason was a `Co-Authored-By` line in one commit message. No AI
account had any access to the repository. **P080:** I chose to turn off automatic co-author lines for future
commits and to explain this in AI-USE.md. Commits in this final repository have no AI co-author line.

---

## 10. Removing the Gemini AI feature (1 Dec)

**P038:** an earlier version of the app had AI features based on Google Gemini. I decided to remove them
completely instead of fixing them or replacing them with another AI provider. The final app has no AI
features and sends no data to any AI service.

---

## 11. Usage limits stopped my work

Claude Code stopped several times because my usage limit was reached: a weekly limit on 15 Nov (reset on
19 Nov), a 5-hour limit on 5 Dec, a weekly limit on 6 Dec (reset on 10 Dec), and a 5-hour limit twice on
11 Dec. Each time I had to wait before I could continue, sometimes in the middle of a problem.
