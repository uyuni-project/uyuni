#!/usr/bin/env bash
# Remove the extended-battery rows. Run before ../scripts/cleanup_lab.sh.
set -euo pipefail

ext="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
docker cp "$ext/cleanup_extended.sql" uyuni-eval-db:/tmp/uyuni-vex-cleanup-extended.sql
docker exec uyuni-eval-db sh -lc \
    'PGPASSWORD="$POSTGRES_PASSWORD" psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d susemanager -f /tmp/uyuni-vex-cleanup-extended.sql'
