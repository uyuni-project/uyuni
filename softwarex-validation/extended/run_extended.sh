#!/usr/bin/env bash
# Run the extended battery (X001-X120) in the lab prepared by ../scripts/setup_lab.sh.
set -euo pipefail

ext="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
runtime=/tmp/uyuni-vex-softwarex
test -f "$runtime/db-was-running" || { echo 'Lab runtime is missing; run ../scripts/setup_lab.sh first.' >&2; exit 2; }
test -f "$runtime/tmp/.xmlrpc-auth.json" || { echo 'Test account is missing; run ../scripts/setup_lab.sh first.' >&2; exit 2; }

# $runtime/tmp is mounted as /tmp inside the lab server.
rm -rf "$runtime/tmp/ext"
mkdir -p "$runtime/tmp/ext"
cp -r "$ext/fixtures" "$ext/expected-results.json" "$ext/run_extended.py" "$runtime/tmp/ext/"

docker exec uyuni-vex-e2e-server env PYTHONPATH=/tmp python3 /tmp/ext/run_extended.py

rm -rf "$ext/evidence"
cp -r "$runtime/tmp/ext/evidence" "$ext/evidence"
mv "$ext/evidence/actual-results.json" "$ext/actual-results.json"

python3 - "$ext/actual-results.json" <<'PY'
import json, sys
cases = json.load(open(sys.argv[1]))["cases"]
count = {k: sum(c["result"] == k for c in cases) for k in ("PASS", "PARTIAL", "FAIL")}
print("Extended battery: {} cases, {} PASS, {} PARTIAL, {} FAIL".format(len(cases), count["PASS"], count["PARTIAL"], count["FAIL"]))
by = {}
for c in cases:
    by.setdefault(c["category"], []).append(c["result"])
for cat in sorted(by):
    r = by[cat]
    print("  {}: {:3d} cases  {:3d} PASS  {:3d} PARTIAL  {:3d} FAIL".format(cat, len(r), r.count("PASS"), r.count("PARTIAL"), r.count("FAIL")))
sys.exit(1 if count["FAIL"] or len(cases) != 120 else 0)
PY
