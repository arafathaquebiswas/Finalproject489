# Use of AI assistance

This project was built with the help of an AI coding assistant (Claude, by Anthropic, running in
Claude Code), working under the direction of the project owner.

**What the assistant did**

- Wrote most of the backend (Django) and Android (Kotlin/Compose) source code, the database
  migrations, the automated tests, the development scripts and these documents, following the owner's
  written brief.
- Ran the backend and Android test suites and the Android builds, and drove the app on an Android
  emulator to check the main flows. The results are recorded in [docs/FINAL-REPORT.md](docs/FINAL-REPORT.md).
- On 11 December 2026, with the owner's permission, added the demo-account list to the debug sign-in page
  and tested the app on the owner's own phone over USB: every role, QR and barcode scanning with the real
  camera, photos, printing, offline sending, Excel sheets, meetings and in-app notifications. It fixed the
  problems it found, including a camera crash, forms that silently dropped a second entry, and meeting
  invitees who had no way to answer. The results are in
  [docs/DEVICE-TEST-REPORT.md](docs/DEVICE-TEST-REPORT.md).

**What it did not do**

- It did not choose or see any real password. The release-key password is entered by the owner at a
  Terminal prompt and kept in the macOS Keychain. Development passwords are random and stay in a git-ignored file.
- It did not sign a release or publish the app.
- On 11 December 2026, at the owner's request, it made this repository's first commit under the owner's own Git
  identity and pushed it to the owner's GitHub repository. It added no AI co-author lines and no AI
  collaborators or bots.

**The app itself contains no AI features.** It does not call any AI or language-model service, and no
business, customer or safety data is sent to one.

**Responsibility.** Test results show what was checked, not that the software is free of defects.
The owner remains responsible for reviewing the code and for testing on real phones and a real server
(see "Externally unverified" in the final report) before the app is used for real business or safety records.
