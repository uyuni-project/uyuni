#!/usr/bin/env bash
# Run only after sql/cleanup.sql and sql/verify-cleanup.sql have succeeded.
set -euo pipefail

runtime_dir="${1:?Usage: stop_lab.sh /absolute/runtime-directory}"
runtime_dir="$(cd "$runtime_dir" && pwd)"
db_was_running="$(cat "$runtime_dir/db-was-running")"
docker stop uyuni-vex-e2e-server
docker rm uyuni-vex-e2e-server
if test "$db_was_running" = false; then
    docker stop uyuni-eval-db
fi
docker run --rm --network none -v "$runtime_dir:/wipe" \
    ghcr.io/uyuni-project/uyuni/ci-test-server-all-in-one-dev:master \
    sh -c 'find /wipe -mindepth 1 -delete'
rmdir "$runtime_dir"
