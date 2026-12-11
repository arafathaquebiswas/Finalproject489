# Installation guide

How to run SafeStitch Business on a Mac for development, and install the app on an emulator or an Android
phone. The commands below are the ones in [../README.md](../README.md) and the project scripts. Release signing,
server deployment and backups are in [RELEASE.md](RELEASE.md).

## 1. What you need

- macOS with Homebrew: `postgresql@17`, `redis` and `livekit`
- Python 3.14
- JDK 17 and the Android SDK (Android Studio installs both), with `adb` on the path
- An Android emulator, or an Android phone with USB debugging turned on
- Several GB of free disk space. On 11 December a second emulator could not start because the Mac had only
  about 4 GB free.

## 2. Server

From the project folder (`SafeStitch-Business`):

```sh
python3.14 -m venv backend/.venv && backend/.venv/bin/pip install -r backend/requirements.txt
scripts/dev.sh seed     # first time only: demo company with two businesses and every role
scripts/dev.sh          # PostgreSQL, Redis, LiveKit, migrations, API on :8000 and the scheduler
```

- The first run writes `backend/.env` with random development secrets. It is git-ignored.
- `scripts/dev.sh status` shows what is running, `scripts/dev.sh stop` stops it, and `scripts/dev.sh test` runs
  the 50 server tests.
- The demo seed only runs on an empty database and only when `DJANGO_DEBUG` is on.

## 3. Android app

```sh
cd android
./gradlew :app:assembleDebug            # app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:testDebugUnitTest        # 31 unit tests
adb install -g app/build/outputs/apk/debug/app-debug.apk
```

- The debug build (`com.safestitch.business.debug`) talks to `http://10.0.2.2:8000`, which is the Mac as seen
  from the emulator.
- The debug APK is about 104 MB. It is not in Git because GitHub refuses files over 100 MB.

## 4. Using a real phone on the same Wi-Fi

Only on a trusted network:

1. Find the Mac's address: `ipconfig getifaddr en0`.
2. In `backend/.env`, add that address to `DJANGO_ALLOWED_HOSTS` and set
   `LIVEKIT_URL=ws://<Mac address>:7880` (needed for calls).
3. Start the server with `HOST=0.0.0.0 scripts/dev.sh`.
4. Install the APK on the phone (`adb install -g …` with the phone connected by USB).
5. In the app, open *Server settings* on the sign-in page and enter `http://<Mac address>:8000`.

If the Mac's address changes, update steps 2 and 5.

## 5. Signing in

On a debug build, the sign-in page lists the demo accounts (`dev.boss`, `dev.holder.a`, `dev.seller.a1`,
`dev.ops.a`, `dev.buyer.a` and others; see [../README.md](../README.md)). Tap one to sign in. The list appears
only when the server runs with `DJANGO_DEBUG` and `DEMO_LOGIN=true` (the dev script's default), and never on
release builds.

The passwords are random and stay on the Mac in `backend/.dev/seed-credentials.txt` (git-ignored). They are
not written in any document.

## 6. Problems I met and how to solve them

| Problem | Cause and fix |
|---|---|
| `zsh: permission denied: scripts/create-upload-key.sh` (P102) | I was in my old `SafeStitch-project` folder, whose script is not executable. Run it from `~/Desktop/SafeStitch-Business` |
| `Release signing is not set up … signing.properties does not exist` (P103) | The upload key has not been created yet. Run `scripts/create-upload-key.sh` first ([RELEASE.md](RELEASE.md)) |
| "Wrong password" for a demo account (P085) | The label (for example `demo.admin.password=`) was typed as part of the password. Only the text after `=` is the password. In the final app, tap the demo account instead |
| The phone cannot reach the server | Check that the phone and the Mac are on the same Wi-Fi, that the server was started with `HOST=0.0.0.0`, and that the address is in `DJANGO_ALLOWED_HOSTS` and in the app's *Server settings* |
| QR codes cannot be scanned on the emulator (P018) | The emulator camera is fake. Test scanning on a real phone |
| The camera was refused for good | Tap *Allow the camera in Settings* under *Scan*, or allow it in the phone's Settings → Apps |
| The first offline equipment lookup is slow on mobile data | It waits about 20 seconds for the connection timeout, then uses the saved list. Later lookups are quick |
| The emulator does not start | Free disk space on the Mac and close other emulators |

## 7. Release build (not done yet)

```sh
scripts/create-upload-key.sh            # once; asks for a password and keeps it in the macOS Keychain
cd android
./gradlew :app:bundleRelease :app:assembleRelease -Psafestitch.apiUrl=https://YOUR-SERVER
```

A real HTTPS server is needed first. See [RELEASE.md](RELEASE.md).
