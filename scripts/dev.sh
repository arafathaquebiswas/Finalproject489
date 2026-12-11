#!/usr/bin/env bash
# SafeStitch development environment — one command.
#
#   scripts/dev.sh            start everything: PostgreSQL, Redis, LiveKit, migrations,
#                             the API on http://127.0.0.1:8000 and the scheduler (Ctrl+C stops the API and scheduler)
#   scripts/dev.sh services   start only PostgreSQL, Redis and LiveKit
#   scripts/dev.sh seed       create the labelled development seed (two businesses, every role)
#   scripts/dev.sh test       run the backend test suite
#   scripts/dev.sh status     show what is running
#   scripts/dev.sh stop       stop PostgreSQL, Redis and LiveKit started by this script
#
# Everything this script creates lives in backend/.dev (ignored by git). The first run
# writes backend/.env with random development secrets; nothing secret is printed.
# Set HOST=0.0.0.0 to let phones on your Wi-Fi reach the API (add your computer's IP
# to DJANGO_ALLOWED_HOSTS in backend/.env).
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
BACKEND="$ROOT/backend"
DEV="$BACKEND/.dev"
PG_BIN="${PG_BIN:-/opt/homebrew/opt/postgresql@17/bin}"
REDIS_BIN="${REDIS_BIN:-$(command -v redis-server || echo /opt/homebrew/bin/redis-server)}"
LIVEKIT_BIN="${LIVEKIT_BIN:-$(command -v livekit-server || echo /opt/homebrew/bin/livekit-server)}"
PY="$BACKEND/.venv/bin/python"
HOST="${HOST:-127.0.0.1}"
PORT="${PORT:-8000}"

say() { printf '\033[1;34m==>\033[0m %s\n' "$*"; }
die() { printf '\033[1;31mError:\033[0m %s\n' "$*" >&2; exit 1; }

ensure_tools() {
  [ -x "$PG_BIN/initdb" ] || die "PostgreSQL 17 not found in $PG_BIN (brew install postgresql@17, or set PG_BIN)."
  [ -x "$REDIS_BIN" ] || die "redis-server not found (brew install redis, or set REDIS_BIN)."
  [ -x "$LIVEKIT_BIN" ] || die "livekit-server not found (brew install livekit, or set LIVEKIT_BIN)."
}

ensure_venv() {
  if [ ! -x "$PY" ]; then
    say "Creating Python environment"
    PYTHON="${PYTHON:-$(command -v python3.14 || command -v python3)}"
    "$PYTHON" -m venv "$BACKEND/.venv"
    "$BACKEND/.venv/bin/pip" install -q --upgrade pip
    "$BACKEND/.venv/bin/pip" install -q -r "$BACKEND/requirements.txt"
  fi
}

rand() { "$PY" -c "import secrets; print(secrets.token_urlsafe($1))"; }

ensure_env() {
  mkdir -p "$DEV"
  chmod 700 "$DEV"
  if [ ! -f "$BACKEND/.env" ]; then
    say "Writing backend/.env with random development secrets"
    umask 077
    cat > "$BACKEND/.env" <<EOF
# Development settings written by scripts/dev.sh. Not for production. Ignored by git.
DJANGO_DEBUG=1
DEMO_LOGIN=true
DJANGO_SECRET_KEY=$(rand 50)
DJANGO_ALLOWED_HOSTS=localhost,127.0.0.1,10.0.2.2
POSTGRES_DB=safestitch
POSTGRES_USER=safestitch
POSTGRES_PASSWORD=$(rand 24)
POSTGRES_HOST=127.0.0.1
POSTGRES_PORT=55432
REDIS_URL=redis://127.0.0.1:56379/0
LIVEKIT_URL=ws://10.0.2.2:7880
LIVEKIT_API_URL=http://127.0.0.1:7880
LIVEKIT_API_KEY=dev$(rand 6 | tr -dc 'a-zA-Z0-9')
LIVEKIT_API_SECRET=$(rand 36)
EOF
    chmod 600 "$BACKEND/.env"
  fi
  set -a
  # shellcheck disable=SC1091
  . "$BACKEND/.env"
  set +a
}

pg_running() { "$PG_BIN/pg_ctl" -D "$DEV/pg" status >/dev/null 2>&1; }

start_postgres() {
  if [ ! -f "$DEV/pg/PG_VERSION" ]; then
    say "Creating the PostgreSQL data folder (backend/.dev/pg)"
    local pwfile="$DEV/.pgpass.tmp"
    (umask 077; printf '%s' "$POSTGRES_PASSWORD" > "$pwfile")
    "$PG_BIN/initdb" -D "$DEV/pg" -U "$POSTGRES_USER" --auth=scram-sha-256 --pwfile="$pwfile" -E UTF8 --locale=C >/dev/null
    rm -f "$pwfile"
  fi
  if ! pg_running; then
    say "Starting PostgreSQL on 127.0.0.1:$POSTGRES_PORT"
    "$PG_BIN/pg_ctl" -D "$DEV/pg" -l "$DEV/postgres.log" -w \
      -o "-p $POSTGRES_PORT -c listen_addresses=127.0.0.1 -k $DEV" start >/dev/null
  fi
  if ! PGPASSWORD="$POSTGRES_PASSWORD" "$PG_BIN/psql" -h 127.0.0.1 -p "$POSTGRES_PORT" -U "$POSTGRES_USER" -d postgres -tAc \
      "SELECT 1 FROM pg_database WHERE datname='$POSTGRES_DB'" | grep -q 1; then
    PGPASSWORD="$POSTGRES_PASSWORD" "$PG_BIN/createdb" -h 127.0.0.1 -p "$POSTGRES_PORT" -U "$POSTGRES_USER" "$POSTGRES_DB"
  fi
}

start_redis() {
  if [ -f "$DEV/redis.pid" ] && kill -0 "$(cat "$DEV/redis.pid")" 2>/dev/null; then return; fi
  say "Starting Redis on 127.0.0.1:56379"
  "$REDIS_BIN" --port 56379 --bind 127.0.0.1 --daemonize yes --dir "$DEV" \
    --pidfile "$DEV/redis.pid" --logfile "$DEV/redis.log" --save "" --appendonly no
}

start_livekit() {
  if [ -f "$DEV/livekit.pid" ] && kill -0 "$(cat "$DEV/livekit.pid")" 2>/dev/null; then return; fi
  say "Starting LiveKit on port 7880"
  (umask 077; cat > "$DEV/livekit.yaml" <<EOF
port: 7880
rtc:
  tcp_port: 7881
  port_range_start: 50000
  port_range_end: 50200
  use_external_ip: false
keys:
  $LIVEKIT_API_KEY: $LIVEKIT_API_SECRET
logging:
  level: info
EOF
  )
  nohup "$LIVEKIT_BIN" --config "$DEV/livekit.yaml" >"$DEV/livekit.log" 2>&1 &
  echo $! > "$DEV/livekit.pid"
}

services() {
  ensure_tools; ensure_venv; ensure_env
  start_postgres; start_redis; start_livekit
}

migrate() {
  say "Applying database migrations"
  (cd "$BACKEND" && "$PY" manage.py migrate --noinput)
}

run_app() {
  services; migrate
  say "API on http://$HOST:$PORT (emulator: http://10.0.2.2:$PORT) — scheduler running — Ctrl+C to stop"
  cd "$BACKEND"
  "$PY" manage.py run_scheduler &
  # Global, not local: the EXIT trap runs after this function has returned.
  SCHEDULER_PID=$!
  trap 'kill "$SCHEDULER_PID" 2>/dev/null || true' EXIT INT TERM
  "$BACKEND/.venv/bin/uvicorn" config.asgi:application --host "$HOST" --port "$PORT" --ws websockets
}

stop_all() {
  [ -f "$DEV/livekit.pid" ] && kill "$(cat "$DEV/livekit.pid")" 2>/dev/null && say "LiveKit stopped"; rm -f "$DEV/livekit.pid"
  [ -f "$DEV/redis.pid" ] && kill "$(cat "$DEV/redis.pid")" 2>/dev/null && say "Redis stopped"; rm -f "$DEV/redis.pid"
  if [ -f "$DEV/pg/PG_VERSION" ] && pg_running; then "$PG_BIN/pg_ctl" -D "$DEV/pg" -m fast stop >/dev/null && say "PostgreSQL stopped"; fi
  return 0
}

status() {
  ensure_env
  pg_running && echo "PostgreSQL: running (port $POSTGRES_PORT)" || echo "PostgreSQL: stopped"
  { [ -f "$DEV/redis.pid" ] && kill -0 "$(cat "$DEV/redis.pid")" 2>/dev/null && echo "Redis: running (port 56379)"; } || echo "Redis: stopped"
  { [ -f "$DEV/livekit.pid" ] && kill -0 "$(cat "$DEV/livekit.pid")" 2>/dev/null && echo "LiveKit: running (port 7880)"; } || echo "LiveKit: stopped"
}

case "${1:-up}" in
  up) run_app ;;
  services) services; migrate ;;
  migrate) services; migrate ;;
  seed) services; migrate; (cd "$BACKEND" && "$PY" manage.py seed_dev) ;;
  test) services; (cd "$BACKEND" && "$BACKEND/.venv/bin/pytest" "${@:2}") ;;
  status) status ;;
  stop) ensure_env; stop_all ;;
  *) die "Unknown command '$1'. Use: up | services | seed | test | status | stop" ;;
esac
