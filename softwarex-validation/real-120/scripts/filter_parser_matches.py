#!/usr/bin/env python3
"""Keep CSAF relationships the current Uyuni parser stores for exact OVAL packages."""
import json,sys
from pathlib import Path
repo=Path(__file__).resolve().parents[3]
sys.path.insert(0,str(repo/'python/spacewalk/server/vex'))
from vex.parser.csaf_parser import CSAFParser
root=Path(__file__).resolve().parents[1]
source=json.loads((root/'rpm-candidate-matches.json').read_text())
parser=CSAFParser();supported={'known_affected','known_not_affected','fixed','under_investigation'}
rows=[];excluded=[]
for row in source['candidates']:
 matches=[]
 for relation in row['csaf_package_matches']:
  platform,parsed_package,_=parser._split_product_reference(relation['product_id'])
  if relation['status'] in supported and platform=='openSUSE Leap 15.6' and parsed_package==relation['package']:
   matches.append(relation)
 names={m['package'] for m in matches}
 rpms=[m for m in row['matches'] if m['package'] in names]
 if rpms:rows.append({**row,'csaf_package_matches':matches,'matches':rpms})
 else:excluded.append({'cve':row['cve_id'],'reason':'NO_PARSER_SUPPORTED_EXACT_PACKAGE_RELATIONSHIP'})
(root/'parser-qualified-rpm-matches.json').write_text(json.dumps({'method':'CSAFParser._split_product_reference exact package; set_status persists known_affected, known_not_affected, fixed, under_investigation','candidates':rows},sort_keys=True,indent=2)+'\n')
(root/'parser-exclusions.json').write_text(json.dumps({'candidates':excluded,'count':len(excluded)},sort_keys=True,indent=2)+'\n')
print({'parser_qualified_cves':len(rows),'excluded_from_847':len(excluded)})
