# My development challenges

Arafat Haque Biswas (24241325) · CSE489 Final Project · SafeStitch Business

This is a short overview of the problems I faced while building my project with AI help. The step-by-step
history of each problem, with my actual prompts, is in
[AI_Prompts/Failed_Attempts.md](AI_Prompts/Failed_Attempts.md). Prompt numbers point to
[AI_Prompts_Complete.md](AI_Prompts_Complete.md).

## 1. One prompt was rarely enough

Most features needed several prompts. For live location I sent P043, P044, P045 and P072, and it still did
not work reliably on my phone. QR scanning needed prompts on 30 Nov (P014, P018, P019, P029–P031) and a full
round of phone testing on 11 Dec. Sometimes I repeated a whole prompt (P005 is the same as P002) or asked
Claude to finish ("complited your work", P016, P071, P113; "do your work again", P101). I learned to paste
the exact error message and describe exactly what I saw on the screen.

## 2. Usage limits

My Claude usage limit stopped my work several times:

- 15 Nov: weekly limit reached; it reset on 19 Nov.
- 5 Dec: 5-hour limit reached during the code audit fixes.
- 6 Dec: weekly limit reached during my 50% milestone work; it reset on 10 Dec.
- 11 Dec: 5-hour limit reached twice, during phone testing.

Each time I had to wait, sometimes in the middle of a problem.

## 3. My MacBook and its storage

My MacBook sometimes froze, crashed or became completely unresponsive while building the app and running
the emulator. On 11 Dec it had only about 4 GB of free storage, and a second emulator could not start because
of this.

## 4. Emulator compared with my real phone

- The emulator's camera is fake (a cartoon room or a test pattern), so I could not test QR codes there (P018).
- Live location moved on the emulator but not properly on my phone (P072, P073).
- An emulator shut down by itself during testing.
- On 11 Dec, testing on my Redmi Note 13 found 17 problems that the emulator and the automated tests had not
  shown. Each fix was built, installed again on my phone and tested again.

## 5. QR codes, barcodes and the camera

This took me almost a full week in total. Problems included: the scanner not working on 30 Nov, barcodes not
being read at all, a website QR code getting the wrong message, an old error staying on screen, no way to
print a label, and a crash when the camera permission was refused. All of these are fixed and were tested on
my phone ([DEVICE-TEST-REPORT.md](DEVICE-TEST-REPORT.md) §3 and §5).

## 6. Server connection

- My phone reaches the server on my Mac only when the Mac's address is set in the app and in the server's
  allowed hosts.
- I typed the label `demo.admin.password=` as part of a password (P085).
- The development script gave an error when I stopped it (P105), and live updates were dropped every few
  seconds by a Redis timeout. Both were fixed.
- A real HTTPS server is not set up yet.

## 7. Offline saving

The hardest bug to notice was silent data loss: when I opened a form again, the server treated my new entry
as a repeat and saved nothing, while the app said "Recorded". It affected the cash entry, expense, order,
payment, hazard report and 11 other forms. It is fixed, and two cash entries in a row now save correctly.

## 8. Features I had to leave out

Live location, real-time movement on maps, indoor navigation (Campus Navigator, 1–5 Dec) and my own 3D map
attempts did not work reliably on a real phone, so I left them out of the final app. Phone push notifications,
calls over mobile data and a signed release are also not finished ([Known_Limitations.md](Known_Limitations.md)).

## 9. Understanding my own app

Because Claude wrote most of the code, I asked many questions to understand it: what each role does, where the
login, photos, reports and QR code are in my code, and how the database is connected (39 of my prompt records
are questions like these). Some I asked in Bangla (P089, P091, P096). I prepared
[Viva_Preparation.md](Viva_Preparation.md) to keep learning the code.

## 10. GitHub authorship

On 5 Dec GitHub showed Claude next to my name on my 50% milestone repository, because one commit message had a
`Co-Authored-By` line (P079). I turned off automatic co-author lines (P080). This final repository's commits
are under my own name, and no AI account is a collaborator.
