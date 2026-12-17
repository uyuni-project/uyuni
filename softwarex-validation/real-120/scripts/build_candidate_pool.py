#!/usr/bin/env python3
"""Inventory real Leap OVAL/CSAF candidates; never infer RPM installability."""
import argparse
import gzip
import hashlib
import json
import re
import tarfile
from collections import Counter, defaultdict
from pathlib import Path
from xml.etree import ElementTree as ET

ap = argparse.ArgumentParser()
ap.add_argument('--oval', type=Path, required=True)
ap.add_argument('--csaf-archive', type=Path, required=True)
ap.add_argument('--csaf-hashes', type=Path, required=True)
ap.add_argument('--intersection', type=Path, required=True)
ap.add_argument('--rpm-root', type=Path, required=True)
ap.add_argument('--output', type=Path, required=True)
a = ap.parse_args()
sha = lambda p: hashlib.file_digest(p.open('rb'), 'sha256').hexdigest()
local = lambda e: e.tag.rsplit('}', 1)[-1]
source = json.loads(a.intersection.read_text())
ids = {r['cve'] for r in source['candidates']}
statuses = {r['cve']: r['vex_statuses'] for r in source['candidates']}
root = ET.parse(gzip.open(a.oval, 'rb')).getroot()
tests = {e.get('id'): e for e in root.iter() if local(e).endswith('_test')}
objects = {e.get('id'): e for e in root.iter() if local(e).endswith('_object')}
states = {e.get('id'): e for e in root.iter() if local(e).endswith('_state')}
records = {c: {'cve_id': c, 'oval_definitions': [], 'csaf_status_keys': statuses[c],
                'csaf_member': 'csaf-vex/' + c.lower() + '.json',
                'csaf_sha256': None, 'packages': [], 'rpm_installability': 'UNVERIFIED'} for c in ids}
cre = re.compile(r'CVE-\d{4}-\d{4,}', re.I)
for d in (e for e in root.iter() if local(e) == 'definition'):
    refs = {m.upper() for e in d.iter() if local(e) == 'reference'
            for m in cre.findall(e.get('ref_id', ''))}
    matched = refs & ids
    if not matched:
        continue
    criteria = []
    for c in (e for e in d.iter() if local(e) == 'criterion'):
        comment = c.get('comment', '')
        if comment == 'openSUSE Leap 15.6 is installed' or not (comment.endswith('is affected') or comment.endswith('is installed')):
            continue
        test = tests.get(c.get('test_ref'))
        if test is None:
            continue
        objref = next((x.get('object_ref') for x in test if local(x) == 'object'), None)
        stateref = next((x.get('state_ref') for x in test if local(x) == 'state'), None)
        obj, state = objects.get(objref), states.get(stateref)
        if obj is None:
            continue
        name = next(((x.text or '') for x in obj if local(x) == 'name'), '')
        if not name:
            continue
        evr = next(({'value': x.text, 'operation': x.get('operation')}
                    for x in state if local(x) == 'evr'), None) if state is not None else None
        criteria.append({'package': name, 'criterion': comment, 'state_evr': evr,
                         'test_ref': c.get('test_ref')})
    for cve in matched:
        records[cve]['oval_definitions'].append(d.get('id'))
        records[cve]['packages'].extend(criteria)
for rec in records.values():
    rec['oval_definitions'] = sorted(set(rec['oval_definitions']))
    rec['packages'] = sorted({json.dumps(x, sort_keys=True) for x in rec['packages']})
    rec['packages'] = [json.loads(x) for x in rec['packages']]

# The manifest was generated from the frozen official CSAF archive. Verify its
# archive checksum separately and use the per-document hashes as the index.
hashes = json.loads(a.csaf_hashes.read_text())
for rec in records.values():
    rec['csaf_sha256'] = hashes.get(rec['cve_id'].lower() + '.json')
if any(x['csaf_sha256'] is None for x in records.values()):
    raise RuntimeError('missing CSAF members in archive hash manifest')

# Local RPM presence is evidence of an artifact, not proof it is installable or vulnerable.
rpms = defaultdict(list)
for p in a.rpm_root.rglob('*.rpm'):
    name = p.name
    for rec in records.values():
        for pkg in rec['packages']:
            if name.startswith(pkg['package'] + '-'):
                rpms[pkg['package']].append(str(p.relative_to(a.rpm_root)))
for rec in records.values():
    rec['local_rpm_paths'] = sorted({p for pkg in rec['packages'] for p in rpms[pkg['package']]})
out = {'source': {'oval_sha256': sha(a.oval), 'csaf_archive_sha256': sha(a.csaf_archive),
                  'intersection_sha256': sha(a.intersection), 'csaf_hash_manifest_sha256': sha(a.csaf_hashes)},
       'criteria': 'CVE in official Leap 15.6 OVAL and SUSE CSAF; retain affected/installed OVAL package criteria; installability remains unverified',
       'candidates': [records[c] for c in sorted(records)]}
a.output.parent.mkdir(parents=True, exist_ok=True)
a.output.write_text(json.dumps(out, indent=2, sort_keys=True) + '\n')
summary = {'unique_cves': len(records), 'with_oval_affected_or_installed_package_criteria': sum(bool(x['packages']) for x in records.values()),
           'with_csaf_document': sum(bool(x['csaf_sha256']) for x in records.values()),
           'unique_oval_packages': len({p['package'] for x in records.values() for p in x['packages']}),
           'with_local_rpm_filename_match': sum(bool(x['local_rpm_paths']) for x in records.values()),
           'verified_installable_vulnerable_rpm': 0}
(a.output.parent / 'candidate-summary.json').write_text(json.dumps(summary, indent=2) + '\n')
print(json.dumps(summary, indent=2))
