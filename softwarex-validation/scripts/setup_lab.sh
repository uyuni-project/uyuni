#!/usr/bin/env bash
set -euo pipefail

bundle="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
repo="$(cd "$bundle/.." && pwd)"
runtime=/tmp/uyuni-vex-softwarex
tested=9027c0c3a59995aaf2154dea66e4b17829c076d0

git -C "$repo" cat-file -e "$tested^{commit}"
git -C "$repo" diff --quiet "$tested" -- java/core/src/main python/spacewalk/server/vex/vex || {
    echo 'VEX production source differs from the tested commit.' >&2
    exit 2
}
test ! -e "$runtime" || { echo 'Lab runtime already exists.' >&2; exit 2; }
bash "$bundle/scripts/start_lab.sh" "$runtime"
docker cp "$bundle/scripts/preflight_guard.sql" uyuni-eval-db:/tmp/uyuni-vex-preflight-guard.sql
docker exec uyuni-eval-db sh -lc \
    'PGPASSWORD="$POSTGRES_PASSWORD" psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d susemanager -f /tmp/uyuni-vex-preflight-guard.sql'
bash "$bundle/scripts/deploy_vex_classes.sh"

cp -r "$repo/python/spacewalk/server/vex/vex" "$runtime/tmp/vex"
mkdir -p "$runtime/tmp/fixtures"
for case in T1 T2 T3 T4a T4b T5 T7a T7b; do
    cp "$bundle/fixtures/$case/csaf.json" "$runtime/tmp/fixtures/$case.json"
done
cp "$bundle/expected-results.json" "$runtime/tmp/expected-results.json"
cp "$bundle/scripts/packageurl.py" "$runtime/tmp/packageurl.py"
cp "$bundle/scripts/run_cases.py" "$runtime/tmp/run_cases.py"
cp "$bundle/scripts/bootstrap_account.py" "$runtime/tmp/bootstrap_account.py"
docker exec uyuni-vex-e2e-server python3 /tmp/bootstrap_account.py
echo 'Disposable Uyuni validation lab ready.'
