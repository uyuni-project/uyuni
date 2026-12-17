#!/usr/bin/env python3
"""Check selected CVE evidence against original OVAL, CSAF, and Uyuni parser."""
import argparse,gzip,hashlib,json,logging,sys
from pathlib import Path
from xml.etree import ElementTree as ET
p=argparse.ArgumentParser();p.add_argument('--bundle',type=Path,default=Path(__file__).resolve().parents[1]);p.add_argument('--output',type=Path);args=p.parse_args()
root=args.bundle.resolve();repo=root.parents[1]
sys.path.insert(0,str(repo/'python/spacewalk/server/vex'))
from vex.parser.csaf_parser import CSAFParser
from vex.data.statuses_enum import Status
logging.disable(logging.CRITICAL)
cases=json.loads((root/'cves.json').read_text())['cases']
selected_defs={d for x in cases for d in x['oval_definitions']};definitions={}
with gzip.open(root/'input/oval/opensuse.leap.15.6.xml.gz','rb') as stream:
 for _,e in ET.iterparse(stream,events=('end',)):
  if e.tag.endswith('definition'):
   if e.get('id') in selected_defs:
    definitions[e.get('id')]={'references':{r.get('ref_id') for r in e.iter() if r.tag.endswith('reference')},'criteria':{(c.get('test_ref'),c.get('comment')) for c in e.iter() if c.tag.endswith('criterion')}}
   e.clear()
status_map={'known_affected':Status.AFFECTED,'known_not_affected':Status.NOT_AFFECTED,'fixed':Status.PATCHED,'under_investigation':Status.UNDER_INVESTIGATION}
results=[]
for x in cases:
 cve=x['cve'];docpath=root/'input/csaf'/Path(x['csaf_document_path']).name
 oval=any(any(cve in (ref or '') for ref in definitions.get(d,{}).get('references',set())) for d in x['oval_definitions'])
 criterion=any((c['test_ref'],c['criterion']) in definitions.get(d,{}).get('criteria',set()) for d in x['oval_definitions'] for c in x['oval_criteria'] if c['package']==x['package'] and c['state_evr']=={'operation':'less than','value':x['oval_vulnerable_threshold_evr']})
 document=docpath.exists() and hashlib.sha256(docpath.read_bytes()).hexdigest()==x['csaf_document_sha256']
 relationship=False;parser_status=False;parse_error=None
 if document:
  doc=json.loads(docpath.read_text())
  for vuln in doc.get('vulnerabilities',[]):
   if vuln.get('cve')!=cve:continue
   for rel in x['csaf_product_platform_relationship']:
    if rel['product_id'].startswith('openSUSE Leap 15.6:') and rel['product_id'] in vuln.get('product_status',{}).get(rel['status'],[]):
     relationship=True
  try:
   parser=CSAFParser();parser.parse(str(docpath))
   for vuln in parser.get_vulnerabilities():
    if vuln.get_id()!=cve:continue
    for rel in x['csaf_product_platform_relationship']:
     status=status_map.get(rel['status']);platform,package,_=parser._split_product_reference(rel['product_id'])
     if status in vuln.get_statuses() and platform=='openSUSE Leap 15.6' and parser.get_product_id_name(platform)=='cpe:/o:opensuse:leap:15.6' and package==x['package'] and package in vuln.get_products_status(status).get(platform,[]):parser_status=True
  except Exception as e:parse_error=type(e).__name__+': '+str(e)
 results.append({'case_id':x['case_id'],'cve':cve,'real_leap_oval_definition':oval,'package_oval_criterion':criterion,'csaf_document_checksum_valid':document,'leap_package_relationship':relationship,'parser_status_supported':parser_status,'parser_error':parse_error})
out={'counts':{k:sum(bool(x[k]) for x in results) for k in ['real_leap_oval_definition','package_oval_criterion','csaf_document_checksum_valid','leap_package_relationship','parser_status_supported']},'cases':results}
path=args.output or root/'eligibility-source-audit.json';path.write_text(json.dumps(out,sort_keys=True,indent=2)+'\n')
print(out['counts']);print('errors',[(x['cve'],x['parser_error']) for x in results if x['parser_error']][:5])
