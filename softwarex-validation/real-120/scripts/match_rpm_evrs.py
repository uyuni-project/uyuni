#!/usr/bin/env python3
"""Find real repository RPM EVRs below OVAL thresholds using librpm."""
import argparse
import json
from pathlib import Path
import rpm
p=argparse.ArgumentParser();p.add_argument('--pool',type=Path,required=True);p.add_argument('--repo-index',type=Path,required=True);p.add_argument('--output',type=Path,required=True);a=p.parse_args()
rows=json.loads(a.pool.read_text())['candidates'];repo=json.loads(a.repo_index.read_text())['packages']
def parse(evr):
 epoch,rest=evr.split(':',1);ver,rel=rest.rsplit('-',1);return epoch,ver,rel
out=[]
for row in rows:
 matches=[]
 for criterion in row['packages']:
  state=criterion['state_evr']
  if not state or state['operation']!='less than' or not state['value']:
   continue
  try: threshold=parse(state['value'])
  except ValueError: continue
  for pkg in repo.get(criterion['package'],[]):
   if pkg['arch'] not in ('x86_64','noarch'):continue
   candidate=(pkg['epoch'] or '0',pkg['version'],pkg['release'])
   try: comparison=rpm.labelCompare(candidate,threshold)
   except Exception:continue
   if comparison<0:
    matches.append({'package':criterion['package'],'threshold':state['value'],
      'installed_evr':candidate[0]+':'+candidate[1]+'-'+candidate[2],
      'arch':pkg['arch'],'source_url':pkg['source_url'],'repository_checksum':pkg['checksum'],
      'oval_definitions':row['oval_definitions']})
 if matches:
  out.append({'cve_id':row['cve_id'],'matches':matches,'csaf_sha256':row['csaf_sha256'],
              'csaf_package_matches':row['csaf_package_matches']})
a.output.write_text(json.dumps({'method':'rpm.labelCompare(candidate, OVAL threshold) < 0; repository metadata only; installation not verified','candidates':out},indent=2,sort_keys=True)+'\n')
print(json.dumps({'cves_with_metadata_vulnerable_rpm':len(out),
                  'cves_with_matching_csaf_package_and_metadata_rpm':sum(any(m['package']==v['package'] for m in r['matches'] for v in r['csaf_package_matches']) for r in out)},indent=2))
