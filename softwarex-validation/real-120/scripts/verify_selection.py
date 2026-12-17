#!/usr/bin/env python3
"""Independently verify the frozen hash order and RPM choice with librpm."""
import hashlib,json
from pathlib import Path
import rpm
root=Path(__file__).resolve().parents[1]
selected=json.loads((root/'cves.json').read_text())['cases']
source=json.loads((root/'parser-qualified-rpm-matches.json').read_text())['candidates']
seed='softwarex-real-120-leap156-v1:'
ordered=sorted(source,key=lambda x:(hashlib.sha256((seed+x['cve_id']).encode()).hexdigest(),x['cve_id']))
assert [x['cve'] for x in selected]==[x['cve_id'] for x in ordered[:120]]
def parse(evr):
 epoch,rest=evr.split(':',1);ver,rel=rest.rsplit('-',1);return epoch,ver,rel
for row,candidate in zip(selected,ordered[:120]):
 products={x['package'] for x in candidate['csaf_package_matches']}
 matches=[x for x in candidate['matches'] if x['package'] in products and x['arch'] in ('x86_64','noarch') and rpm.labelCompare(parse(x['installed_evr']),parse(x['threshold']))<0]
 matches=[x for x in matches if x['arch']=='x86_64'] or matches
 best=[]
 for x in matches:
  if not best or rpm.labelCompare(parse(x['installed_evr']),parse(best[0]['installed_evr']))>0:best=[x]
  elif rpm.labelCompare(parse(x['installed_evr']),parse(best[0]['installed_evr']))==0:best.append(x)
 best.sort(key=lambda x:(x['package'],x['source_url'].split('/')[-1]))
 assert row['package']==best[0]['package'] and row['vulnerable_evr']==best[0]['installed_evr'] and row['rpm_repository_source']==best[0]['source_url'],row['cve']
print('Verified 120 hash positions and RPM choices using rpm.labelCompare')
