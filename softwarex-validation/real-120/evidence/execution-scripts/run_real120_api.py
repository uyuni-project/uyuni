import csv
import datetime
import json
import os
import ssl
import sys
import time
import xmlrpc.client

phase = sys.argv[1]
if phase not in ('baseline', 'vex'):
    raise SystemExit('phase must be baseline or vex')
cases = json.load(open('/tmp/real120-cves.json', encoding='utf-8'))['cases']
with open('/tmp/.xmlrpc-auth.json', encoding='utf-8') as stream:
    auth = json.load(stream)
api = xmlrpc.client.ServerProxy('https://localhost/rpc/api', context=ssl._create_unverified_context(), allow_none=True)
raw_dir = '/tmp/real120-' + phase + '-raw'
os.makedirs(raw_dir, exist_ok=True)
method = api.audit.listSystemsByPatchStatus if phase == 'baseline' else api.audit.listSystemsByPatchStatusVEX
started = datetime.datetime.utcnow().isoformat() + 'Z'
start_clock = time.monotonic()
session = api.auth.login(auth['user'], auth['password'])
records = []
try:
    for case in cases:
        stamp = datetime.datetime.utcnow().isoformat() + 'Z'
        response = None
        error = None
        try:
            response = method(session, case['cve'])
        except Exception as exc:
            error = type(exc).__name__ + ': ' + str(exc)
        target = next((row for row in response or [] if row.get('system_id') == 1000010003), None)
        record = {
            'case_id': case['case_id'],
            'cve': case['cve'],
            'system_id': 1000010003,
            'package': case['package'],
            'installed_evr': case['vulnerable_evr'],
            'oval_comparison_operator': case['oval_comparison_operator'],
            'oval_vulnerable_threshold_evr': case['oval_vulnerable_threshold_evr'],
            'status': target.get('patch_status') if target else None,
            'error': error if error else ('TARGET_MISSING_FROM_RESPONSE' if target is None else None),
            'timestamp_utc': stamp,
            'raw_path': phase + '/raw/' + case['case_id'] + '.json',
        }
        records.append(record)
        with open(os.path.join(raw_dir, case['case_id'] + '.json'), 'w', encoding='utf-8') as stream:
            json.dump({'case_id': case['case_id'], 'cve': case['cve'], 'method': 'audit.listSystemsByPatchStatus' + ('VEX' if phase == 'vex' else ''), 'timestamp_utc': stamp, 'response': response, 'error': error}, stream, indent=2, ensure_ascii=False)
            stream.write('\n')
finally:
    api.auth.logout(session)
ended = datetime.datetime.utcnow().isoformat() + 'Z'
out = {'phase': phase, 'method': 'audit.listSystemsByPatchStatus' + ('VEX' if phase == 'vex' else ''), 'system_id': 1000010003, 'started_utc': started, 'ended_utc': ended, 'runtime_seconds': round(time.monotonic() - start_clock, 3), 'cases': records}
with open('/tmp/real120-' + phase + '-results.json', 'w', encoding='utf-8') as stream:
    json.dump(out, stream, indent=2, ensure_ascii=False)
    stream.write('\n')
with open('/tmp/real120-' + phase + '-results.csv', 'w', newline='', encoding='utf-8') as stream:
    writer = csv.DictWriter(stream, fieldnames=list(records[0]))
    writer.writeheader()
    writer.writerows(records)
from collections import Counter
print(phase, 'cases', len(records), 'runtime_seconds', out['runtime_seconds'], 'status_counts', dict(Counter(x['status'] for x in records)), 'errors', sum(bool(x['error']) for x in records))
