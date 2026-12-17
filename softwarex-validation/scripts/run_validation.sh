#!/usr/bin/env bash
set -euo pipefail

docker exec uyuni-vex-e2e-server env PYTHONPATH=/tmp python3 /tmp/run_cases.py
docker exec uyuni-vex-e2e-server python3 -c \
    'import json; r=json.load(open("/tmp/evidence/actual-results.json"))["cases"]; assert len(r)==9; assert sum(x["result"]=="PASS" for x in r)==7; assert sum(x["result"]=="PARTIAL" for x in r)==2; assert not any(x["result"]=="FAIL" for x in r)'
