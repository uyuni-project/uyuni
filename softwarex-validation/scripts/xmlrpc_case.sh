#!/usr/bin/env bash
set -euo pipefail

case_id="${1:-}"
case "$case_id" in
    T1) cve=CVE-2099-0101 ;;
    T3) cve=CVE-2099-0103 ;;
    *) echo 'Usage: xmlrpc_case.sh T1|T3' >&2; exit 2 ;;
esac

docker exec -i uyuni-vex-e2e-server python3 - "$cve" <<'PY'
import json
import ssl
import sys
import xmlrpc.client

cve = sys.argv[1]
with open('/tmp/.xmlrpc-auth.json', encoding='utf-8') as stream:
    auth = json.load(stream)
api = xmlrpc.client.ServerProxy(
    'https://localhost/rpc/api',
    context=ssl._create_unverified_context(),
    allow_none=True,
)
try:
    session = api.auth.login(auth['user'], auth['password'])
    try:
        response = api.audit.listSystemsByPatchStatusVEX(session, cve)
    finally:
        api.auth.logout(session)
except Exception:
    raise SystemExit('XML-RPC call failed')
print('CVE: ' + cve)
print('XML-RPC method: audit.listSystemsByPatchStatusVEX')
print()
print(json.dumps(response, indent=2, ensure_ascii=False))
PY
