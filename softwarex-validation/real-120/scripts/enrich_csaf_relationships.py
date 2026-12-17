#!/usr/bin/env python3
"""Verify package-level SUSE CSAF relationships for OVAL package candidates."""
import argparse
import hashlib
import json
import tarfile
from pathlib import Path

ap = argparse.ArgumentParser()
ap.add_argument('--pool', type=Path, required=True)
ap.add_argument('--archive', type=Path, required=True)
a = ap.parse_args()
data = json.loads(a.pool.read_text())
rows = {r['csaf_member']: r for r in data['candidates'] if r['packages']}
for row in data['candidates']:
    row['csaf_package_matches'] = []
    row['csaf_document_id'] = None
prefix = 'openSUSE Leap 15.6:'
seen = set()
with tarfile.open(a.archive, 'r:bz2') as archive:
    for member in archive:
        row = rows.get(member.name)
        if row is None:
            continue
        stream = archive.extractfile(member)
        if stream is None:
            raise RuntimeError(member.name)
        raw = stream.read()
        if hashlib.sha256(raw).hexdigest() != row['csaf_sha256']:
            raise RuntimeError('CSAF checksum mismatch: ' + member.name)
        doc = json.loads(raw)
        row['csaf_document_id'] = doc.get('document', {}).get('tracking', {}).get('id')
        names = {p['package'] for p in row['packages']}
        matches = []
        for vuln in doc.get('vulnerabilities', []):
            if vuln.get('cve', '').upper() != row['cve_id']:
                continue
            for status, ids in vuln.get('product_status', {}).items():
                for product_id in ids:
                    if not product_id.startswith(prefix):
                        continue
                    suffix = product_id[len(prefix):]
                    for name in names:
                        if suffix == name or suffix.startswith(name + '-'):
                            matches.append({'package': name, 'status': status, 'product_id': product_id})
        row['csaf_package_matches'] = sorted(matches, key=lambda x:(x['package'],x['status'],x['product_id']))
        seen.add(member.name)
if seen != set(rows):
    raise RuntimeError('missing CSAF document(s): '+str(len(set(rows)-seen)))
a.pool.write_text(json.dumps(data, indent=2, sort_keys=True)+'\n')
print(json.dumps({'oval_package_candidate_cves':len(rows),'csaf_package_match_cves':sum(bool(x['csaf_package_matches']) for x in data['candidates'])},indent=2))
