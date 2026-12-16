#!/usr/bin/env bash
set -euo pipefail

bundle="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
runtime=/tmp/uyuni-vex-softwarex
test -f "$runtime/db-was-running" || { echo 'Lab runtime is missing.' >&2; exit 2; }

docker cp "$bundle/scripts/delete_test_account.py" uyuni-vex-e2e-server:/tmp/delete_test_account.py
docker exec uyuni-vex-e2e-server python3 /tmp/delete_test_account.py
docker cp "$bundle/scripts/cleanup.sql" uyuni-eval-db:/tmp/uyuni-vex-cleanup.sql
docker exec uyuni-eval-db sh -lc \
    'PGPASSWORD="$POSTGRES_PASSWORD" psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d susemanager -f /tmp/uyuni-vex-cleanup.sql'
docker cp "$bundle/scripts/verify-cleanup.sql" uyuni-eval-db:/tmp/uyuni-vex-verify-cleanup.sql
docker exec uyuni-eval-db sh -lc \
    'PGPASSWORD="$POSTGRES_PASSWORD" psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d susemanager -f /tmp/uyuni-vex-verify-cleanup.sql'
bash "$bundle/scripts/stop_lab.sh" "$runtime"
