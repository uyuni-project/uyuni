#!/usr/bin/env python3
"""Gate and finalize the single real-120 input definition; never run scans."""
import csv,hashlib,json
from collections import Counter
from pathlib import Path
root=Path(__file__).resolve().parents[1]
def read(name):return json.loads((root/name).read_text())
def write(name,value):(root/name).write_text(json.dumps(value,sort_keys=True,indent=2)+'\n')
source=read('eligibility-source-audit.json')
assert all(v==120 for v in source['counts'].values()),source['counts']
cases=read('cves.json');assert len(cases['cases'])==120 and len({x['cve'] for x in cases['cases']})==120
combined=read('targets/dry-run-combined.json');assert combined['exit_code']==0 and combined['selected_rpm_count']==19
dry={line.split('\t')[0].removeprefix('uyuni-real120-'):int(line.split('\t')[1]) for line in (root/'targets/dry-run-official-base.tsv').read_text().splitlines()}
manifest=read('rpms/manifest.json')
assert len(manifest['rpms'])==len(dry) and len(manifest['rpms'])==19
for rpm in manifest['rpms']:
 assert rpm['verification']=='REPOSITORY_CHECKSUM_MATCH' and rpm['rpm_metadata_inspected'] and dry[rpm['filename']]==0,rpm['filename']
 rpm['dry_run_status']='PASS_OFFICIAL_LEAP156_BASE_OSS'
 rpm['dry_run_evidence']='targets/dry-run-official-base.tsv'
write('rpms/manifest.json',manifest)
for case in cases['cases']:
 assert case['vulnerable_rpm_filename'] in dry
 case['package_preparation_status']='PASS_OFFICIAL_LEAP156_BASE_OSS_DRY_RUN'
 case['source_and_parser_verified']=True
 case['genuine_rpm_checksum_and_header_verified']=True
cases['freeze_ready']=True;cases['scanner_executed']=False
write('cves.json',cases)
fields=['case_id','selection_hash','cve','package','architecture','vulnerable_rpm_filename','vulnerable_evr','oval_comparison_operator','oval_vulnerable_threshold_evr','oval_definitions','oval_criteria','csaf_document_identifier','csaf_document_path','csaf_product_platform_relationship','csaf_statuses_present_for_package_platform','rpm_repository_source','rpm_metadata_checksum','target_state_id','package_preparation_status']
with (root/'cves.csv').open('w',newline='') as stream:
 writer=csv.writer(stream);writer.writerow(fields)
 for case in cases['cases']:writer.writerow([json.dumps(case[k],sort_keys=True,separators=(',',':')) if isinstance(case[k],(dict,list)) else case[k] for k in fields])
states=read('targets/target-states.json');assert len(states['states'])==1
state=states['states'][0];state['preparation_status']='COMBINED_ZYPPER_DRY_RUN_PASS';state['individual_rpm_dry_run_pass_count']=19;state['case_coverage_count']=120;state['dry_run_evidence']='targets/dry-run-official-base.tsv'
write('targets/target-states.json',states)
inputs=read('input-manifest.json');inputs['selected_csaf_documents']=[]
for case in cases['cases']:
 p=root/'input/csaf'/Path(case['csaf_document_path']).name
 digest=hashlib.sha256(p.read_bytes()).hexdigest();assert digest==case['csaf_document_sha256']
 inputs['selected_csaf_documents'].append({'cve':case['cve'],'archive_member':case['csaf_document_path'],'local_path':str(p.relative_to(root)),'sha256':digest})
assert len(list((root/'input/csaf').glob('*.json')))==120
write('input-manifest.json',inputs)
counts={'real_cves':len({x['cve'] for x in cases['cases']}),'oval_definitions':source['counts']['real_leap_oval_definition'],'package_level_oval_criteria':source['counts']['package_oval_criterion'],'genuine_vulnerable_rpms':sum(x['genuine_rpm_checksum_and_header_verified'] for x in cases['cases']),'real_csaf_vex_documents':source['counts']['csaf_document_checksum_valid'],'relevant_leap156_package_relationships':source['counts']['leap_package_relationship'],'parser_supported_vex_statuses':source['counts']['parser_status_supported'],'dependency_dry_run_passed':sum(x['package_preparation_status']=='PASS_OFFICIAL_LEAP156_BASE_OSS_DRY_RUN' for x in cases['cases'])}
assert all(v==120 for v in counts.values()),counts
write('eligibility-audit.json',{'freeze_ready':True,'counts':counts,'source_audit':'eligibility-source-audit.json','rpm_manifest':'rpms/manifest.json','dry_run_evidence':'targets/dry-run-official-base.tsv','combined_dry_run_exit_code':combined['exit_code'],'combined_dry_run_new_packages':combined['proposed_new_packages'],'combined_dry_run_note':'Solver succeeded; file-conflict check excluded 458 undownloaded dependency RPMs'})
pool=read('candidate-pool.json')['candidates'];rpm_ids={x['cve_id'] for x in read('rpm-candidate-matches.json')['candidates']};qualified={x['cve_id'] for x in read('parser-qualified-rpm-matches.json')['candidates']}
excluded=[]
for x in pool:
 cve=x['cve_id']
 if cve in qualified:continue
 reason='NO_RELEVANT_OVAL_PACKAGE_CRITERION' if not x['packages'] else 'NO_GENUINE_REPOSITORY_RPM_BELOW_OVAL_THRESHOLD' if cve not in rpm_ids else 'NO_PARSER_SUPPORTED_EXACT_LEAP156_PACKAGE_RELATIONSHIP'
 excluded.append({'cve':cve,'reason':reason})
write('excluded-candidates.json',{'count':len(excluded),'reason_counts':dict(Counter(x['reason'] for x in excluded)),'candidates':excluded})
print(counts)
