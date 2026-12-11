# Release, deployment and backups

## 1. Android release build

The release build is shrunk with R8, encrypted connections only, and signed with your **upload key**.
The project never contains the key or its password.

### One-time: create the upload key

Run this in your own Terminal window (not through a script runner or a chat tool):

```sh
scripts/create-upload-key.sh
```

- You choose the password. macOS asks for it twice and stores it in your login Keychain as
  `SafeStitch-Business-upload-keystore`. It is never shown or written to a file.
- The keystore (`upload-keystore.p12`) and `signing.properties` are written to
  `~/.android-keystores/safestitch-business/`, outside the project.
- The script prints the key's SHA-256 fingerprint, which is public. Google Play asks for it when you
  register the upload key.
- **Back up the keystore file and its password together** in a safe, private place. The script refuses to
  replace an existing key.
- Do not reuse the upload key of the earlier SafeStitch project.

### Build

```sh
cd android
./gradlew :app:bundleRelease :app:assembleRelease -Psafestitch.apiUrl=https://YOUR-SERVER
```

- `bundleRelease` → `app/build/outputs/bundle/release/app-release.aab` (for Google Play).
- `assembleRelease` → `app/build/outputs/apk/release/app-release.apk` (for direct installs).
- The server address must start with `https://`. People can still change it on the phone (*Server settings*).
- On the first build, macOS may ask whether `security` may read the Keychain item. Choose *Allow*.
- Without the key, the build stops with a message saying what is missing. It never falls back to the debug key.
- On a machine without the Keychain, set `SAFESTITCH_BUSINESS_KEYSTORE_PASSWORD` for that one command, and point
  `SAFESTITCH_BUSINESS_SIGNING_PROPERTIES` at a `signing.properties` file.
- Raise `versionCode` (and usually `versionName`) in `android/version.properties` before each Play upload.

### Checking the shrunk build without the upload key

`releaseCheck` is the release build (same R8 and resource shrinking) signed with the debug key, pointed
at the development server and allowed to use plain HTTP. It installs as a separate app
(`com.safestitch.business.check`). Use it only for testing and never distribute it.

```sh
cd android && ./gradlew :app:assembleReleaseCheck
adb install -g app/build/outputs/apk/releaseCheck/app-releaseCheck.apk
```

### Optional: push notifications (FCM)

1. Create a Firebase project and add an Android app with the package `com.safestitch.business`.
2. Put its values in `android/fcm.local.properties` (git-ignored):
   `fcm.appId=…`, `fcm.apiKey=…`, `fcm.projectId=…`, `fcm.senderId=…`
3. On the server, set `FCM_PROJECT_ID` and `FCM_SERVICE_ACCOUNT_FILE` (path to a service-account JSON
   kept outside the project).

Without these, the inbox and live updates work fully, and push deliveries are recorded as *skipped*.

## 2. Server deployment

Requirements: Python 3.14, PostgreSQL 17, Redis (developed against 8.x), a LiveKit server reachable by the phones,
and an HTTPS reverse proxy (for example nginx or Caddy) that also forwards WebSockets.

1. `python3.14 -m venv backend/.venv && backend/.venv/bin/pip install -r backend/requirements.txt` (all versions are pinned).
2. Create `backend/.env` from `backend/.env.example`:
   - `DJANGO_DEBUG=false`, a long random `DJANGO_SECRET_KEY`, and `DJANGO_ALLOWED_HOSTS` set to your domain.
   - The PostgreSQL and `REDIS_URL` settings.
   - `PRIVATE_MEDIA_ROOT`: a private folder outside any web root. Uploaded files are served only by the API
     after a permission check.
   - `LIVEKIT_URL` (the `wss://` address the phones use), plus `LIVEKIT_API_URL`, `LIVEKIT_API_KEY` and `LIVEKIT_API_SECRET`.
   - Optional FCM settings (above).

   Keep `.env` readable only by the service user (`chmod 600`). It is git-ignored.
3. From `backend/`, with `.env` loaded: `.venv/bin/python manage.py migrate`
4. Run two long-lived processes (for example as systemd services), from `backend/`:
   - API: `.venv/bin/uvicorn config.asgi:application --host 127.0.0.1 --port 8000 --ws websockets`
   - Scheduler, a pass every 15 seconds (missed calls, meeting reminders, push retries, overdue hazards):
     `.venv/bin/python manage.py run_scheduler`
5. Proxy `https://YOUR-SERVER/` to the API. Forward the WebSocket `Upgrade` headers for `/ws/events/`, and set `X-Forwarded-Proto`.
6. Open the app, enter the server address and complete first-run setup to create the company and its Main Boss.

Never run `seed_dev` on a real server: it creates demo businesses and demo accounts (all labelled `[DEV SEED]`).

## 3. Backups and restore

Back up **both** the database and the private files folder, at the same time, every day. Keep copies off the server.

```sh
# backup (from backend/, with .env loaded)
pg_dump --format=custom --file=safestitch-$(date +%F).dump "$POSTGRES_DB"
tar -czf private-media-$(date +%F).tar.gz -C "$PRIVATE_MEDIA_ROOT" .

# restore into an empty database and folder, with the API and scheduler stopped
pg_restore --clean --if-exists --no-owner --dbname="$POSTGRES_DB" safestitch-YYYY-MM-DD.dump
tar -xzf private-media-YYYY-MM-DD.tar.gz -C "$PRIVATE_MEDIA_ROOT"
```

Use the connection settings from `.env` (`-h`, `-p`, `-U`, with the password in `~/.pgpass` or `PGPASSWORD`).
Test a restore on a spare machine at least once before relying on the backups.
