#!/bin/bash
# H43 drill 2 phone restore drill against a disposable database on the test PostgreSQL.
# Creates a fresh database and temp DATA_DIR/BACKUP_DIR, runs alembic upgrade head,
# runs api/scripts/phone_restore_drill.py with FARMEEZ_H43_DRILL=1, and drops the
# disposable database and temp folders on exit.
# Usage: bash tools/phone-restore-drill.sh
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
API="$ROOT/api"
VENV="${FARMEEZ_VENV:-$HOME/.local/share/farmeez-m1-test/venv}"
PGHOST="${FARMEEZ_DRILL_PGHOST:-127.0.0.1}"
PGPORT="${FARMEEZ_DRILL_PGPORT:-55434}"
# The caller may point at test pg_dump/pg_restore wrappers; nothing private is baked in.
[ -n "${FARMEEZ_TEST_BIN:-}" ] && export PATH="$FARMEEZ_TEST_BIN:$PATH"

id="$(python3 -c 'import uuid; print(uuid.uuid4().hex[:8])')"
db="farmeez_drill_$id"
mkdir -p /tmp/opencode
tmpdir="$(mktemp -d /tmp/farmeez-h43-drill-XXXXXX)"
export FARMEEZ_H43_DRILL=1
export DATA_DIR="$tmpdir/data"
export BACKUP_DIR="$tmpdir/backups"
export DATABASE_URL="postgresql+asyncpg://farmeez:farmeez@$PGHOST:$PGPORT/$db"
export MQTT_ENABLED=false
export SCHEDULER_ENABLED=false
export SECRET_KEY="drill-secret-key-that-is-long-enough-123"
export INGEST_KEY="drill-ingest"
mkdir -p "$DATA_DIR/photos" "$BACKUP_DIR"

pg_admin() {
  "$VENV/bin/python" - "$1" "$PGHOST" "$PGPORT" "${2:-}" <<'PY'
import asyncio, asyncpg, sys
action, host, port = sys.argv[1], sys.argv[2], sys.argv[3]
prefix = sys.argv[4] if len(sys.argv) > 4 else None

async def main():
    conn = await asyncpg.connect(f"postgresql://farmeez:farmeez@{host}:{port}/postgres")
    try:
        if action == "create":
            await conn.execute(f'CREATE DATABASE "{prefix}"')
        elif action == "drop-db":
            await conn.execute(f'DROP DATABASE IF EXISTS "{prefix}" WITH (FORCE)')
        elif action == "drop-prefix":
            rows = await conn.fetch(
                "SELECT datname FROM pg_database WHERE left(datname, length($1)) = $1",
                prefix,
            )
            for row in rows:
                await conn.execute(f'DROP DATABASE IF EXISTS "{row["datname"]}" WITH (FORCE)')
        elif action == "list-prefix":
            rows = await conn.fetch(
                "SELECT datname FROM pg_database WHERE left(datname, length($1)) = $1",
                prefix,
            )
            print("\n".join(sorted(r["datname"] for r in rows)))
    finally:
        await conn.close()

asyncio.run(main())
PY
}

before_restore="$(pg_admin list-prefix 'farmeez_restore_')"
cleanup() {
  pg_admin drop-prefix "$db" || true
  for name in $(pg_admin list-prefix 'farmeez_restore_'); do
    if ! grep -qx "$name" <<<"$before_restore"; then
      pg_admin drop-db "$name" || true
    fi
  done
  rm -rf "$tmpdir"
}
trap cleanup EXIT

pg_admin create "$db"
echo "H43 drill 2: disposable database=$db host=$PGHOST port=$PGPORT tmpdir=$tmpdir"
(cd "$API" && "$VENV/bin/alembic" upgrade head >/dev/null)
"$VENV/bin/python" "$API/scripts/phone_restore_drill.py"
