#!/usr/bin/env python3
"""Freeze real-CVE sample from checked OVAL/CSAF/RPM intersections."""
import csv, hashlib, json, os, urllib.parse
from pathlib import Path

ROOT=Path(__file__).resolve().parents[1]
SEED='softwarex-real-120-leap156-v1:'
def load(name): return json.loads((ROOT/name).read_text())
def dump(name, obj):
 p=ROOT/name; p.parent.mkdir(parents=True,exist_ok=True)
 p.write_text(json.dumps(obj,sort_keys=True,indent=2,ensure_ascii=False)+'\n')
def evr_tuple(s):
 epoch,rest=s.split(':',1); version,release=rest.rsplit('-',1)
 return (epoch,version,release)
def rpmvercmp(a,b):
 if a==b:return 0
 i=j=0
 while True:
  while i<len(a) and not a[i].isalnum() and a[i] not in '~^':i+=1
  while j<len(b) and not b[j].isalnum() and b[j] not in '~^':j+=1
  if (i<len(a) and a[i]=='~') or (j<len(b) and b[j]=='~'):
   if i>=len(a) or a[i]!='~':return 1
   if j>=len(b) or b[j]!='~':return -1
   i+=1;j+=1;continue
  if (i<len(a) and a[i]=='^') or (j<len(b) and b[j]=='^'):
   if i>=len(a):return -1
   if j>=len(b):return 1
   if a[i]!='^':return 1
   if b[j]!='^':return -1
   i+=1;j+=1;continue
  if i>=len(a) or j>=len(b):break
  numeric=a[i].isdigit(); start_i=i;start_j=j
  if numeric:
   while i<len(a) and a[i].isdigit():i+=1
   while j<len(b) and b[j].isdigit():j+=1
  else:
   while i<len(a) and a[i].isalpha():i+=1
   while j<len(b) and b[j].isalpha():j+=1
  if start_i==i:return -1
  if start_j==j:return 1 if numeric else -1
  x=a[start_i:i];y=b[start_j:j]
  if numeric:
   x=x.lstrip('0');y=y.lstrip('0')
   if len(x)!=len(y):return 1 if len(x)>len(y) else -1
  if x!=y:return 1 if x>y else -1
 if i>=len(a) and j>=len(b):return 0
 return -1 if i>=len(a) else 1

def cmp(a,b):
 x=evr_tuple(a);y=evr_tuple(b)
 for i in range(3):
  c=(int(x[i])>int(y[i]))-(int(x[i])<int(y[i])) if i==0 else rpmvercmp(x[i],y[i])
  if c:return c
 return 0
def better(a,b):
 if b is None:return True
 if a['arch']!=b['arch']:return a['arch']=='x86_64'
 c=cmp(a['installed_evr'],b['installed_evr'])
 if c:return c>0
 return (a['package'],a['source_url'].split('/')[-1])<(b['package'],b['source_url'].split('/')[-1])

pool={x['cve_id']:x for x in load('candidate-pool.json')['candidates']}
rows=[];excluded=[]
for candidate in load('parser-qualified-rpm-matches.json')['candidates']:
 cve=candidate['cve_id']; source=pool[cve]
 supported_statuses={'known_affected','known_not_affected','fixed','under_investigation'}
 csaf_packages={m['package'] for m in candidate['csaf_package_matches'] if m['status'] in supported_statuses}
 possible=[m for m in candidate['matches'] if m['package'] in csaf_packages and m['arch'] in ('x86_64','noarch') and cmp(m['installed_evr'],m['threshold'])<0]
 if not possible:
  excluded.append({'cve':cve,'reason':'No RPM criterion with matching Leap 15.6 CSAF package product'});continue
 best=None
 for m in possible:
  if better(m,best):best=m
 related=[m for m in candidate['csaf_package_matches'] if m['package']==best['package'] and m['status'] in supported_statuses]
 criteria=[p for p in source['packages'] if p['package']==best['package'] and p['state_evr']['value']==best['threshold'] and p['state_evr']['operation']=='less than']
 if not criteria:
  excluded.append({'cve':cve,'reason':'No matching strict less-than OVAL criterion'});continue
 fn=urllib.parse.unquote(urllib.parse.urlparse(best['source_url']).path.split('/')[-1])
 rows.append({'selection_hash':hashlib.sha256((SEED+cve).encode()).hexdigest(),'cve':cve,'package':best['package'],'architecture':best['arch'],'vulnerable_rpm_filename':fn,'vulnerable_evr':best['installed_evr'],'oval_comparison_operator':'less than','oval_vulnerable_threshold_evr':best['threshold'],'oval_definitions':best['oval_definitions'],'oval_criteria':criteria,'csaf_document_identifier':source['csaf_document_id'],'csaf_document_path':source['csaf_member'],'csaf_document_sha256':source['csaf_sha256'],'csaf_product_platform_relationship':related,'csaf_statuses_present_for_package_platform':sorted(set(m['status'] for m in related)),'rpm_repository_source':best['source_url'],'rpm_metadata_checksum':best['repository_checksum']})
rows.sort(key=lambda x:(x['selection_hash'],x['cve']))
if len(rows)<120:raise SystemExit(f'Only {len(rows)} eligible')
selected=rows[:120]
for i,r in enumerate(selected,1):r['case_id']=f'R{i:03d}'
# First-fit target states, with each package pinned to one RPM/EVR per state.
states=[]
for row in selected:
 for state in states:
  prior=state['packages'].get(row['package'])
  if prior is None or prior['vulnerable_rpm_filename']==row['vulnerable_rpm_filename']:break
 else:
  state={'state_id':f'S{len(states)+1:03d}','packages':{},'case_ids':[],'cves':[],'conflicts_with':[],'separate_target_required':True};states.append(state)
 state['packages'][row['package']]={'package':row['package'],'evr':row['vulnerable_evr'],'architecture':row['architecture'],'vulnerable_rpm_filename':row['vulnerable_rpm_filename'],'source_url':row['rpm_repository_source']}
 state['case_ids'].append(row['case_id']);state['cves'].append(row['cve']);row['target_state_id']=state['state_id']
for state in states:
 state['packages']=sorted(state['packages'].values(),key=lambda x:x['package'])
 state['rpm_files']=sorted(set(x['vulnerable_rpm_filename'] for x in state['packages']))
 state['preparation_commands']=['zypper --non-interactive install --oldpackage '+ ' '.join('/rpms/'+x for x in state['rpm_files']),'rpm -qa --qf "%{NAME} %{EPOCHNUM}:%{VERSION}-%{RELEASE} %{ARCH}\\n" > package-inventory-test-state.txt']
 for other in states:
  if other is state:continue
  conflicts=[]
  for p in state['packages']:
   for q in other['packages']:
    if p['package']==q['package'] and p['vulnerable_rpm_filename']!=q['vulnerable_rpm_filename']:conflicts.append(p['package'])
  if conflicts:state['conflicts_with'].append({'state_id':other['state_id'],'packages':sorted(set(conflicts))})
manifest={}
for row in selected:
 fn=row['vulnerable_rpm_filename'];manifest[fn]={'url':row['rpm_repository_source'],'filename':fn,'package':row['package'],'evr':row['vulnerable_evr'],'architecture':row['architecture'],'metadata_checksum':row['rpm_metadata_checksum'],'sha256':None,'rpm_metadata_inspected':False}
dump('eligible-candidates.json',{'selection_seed':SEED,'count':len(rows),'candidates':rows})
dump('excluded-candidates.json',{'count':len(excluded),'candidates':excluded})
dump('cves.json',{'experiment':'new real CVE Leap 15.6 evaluation','selection_seed':SEED,'cases':selected})
csv_fields=['case_id','selection_hash','cve','package','architecture','vulnerable_rpm_filename','vulnerable_evr','oval_comparison_operator','oval_vulnerable_threshold_evr','oval_definitions','oval_criteria','csaf_document_identifier','csaf_document_path','csaf_product_platform_relationship','csaf_statuses_present_for_package_platform','rpm_repository_source','rpm_metadata_checksum','target_state_id']
with (ROOT/'cves.csv').open('w',newline='') as f:
 w=csv.writer(f);w.writerow(csv_fields)
 for r in selected:w.writerow([json.dumps(r[k],sort_keys=True,separators=(',',':')) if isinstance(r[k],(dict,list)) else r[k] for k in csv_fields])
dump('targets/target-states.json',{'method':'deterministic first-fit in selected case order; packages at one exact RPM per state','states':states})
dump('rpms/manifest.json',{'rpms':sorted(manifest.values(),key=lambda x:x['filename'])})
print(json.dumps({'eligible':len(rows),'selected':len(selected),'unique_packages':len(set(x['package'] for x in selected)),'unique_rpms':len(manifest),'target_states':len(states),'state_sizes':[len(x['case_ids']) for x in states]},indent=2))
