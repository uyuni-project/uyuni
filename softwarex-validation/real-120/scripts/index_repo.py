#!/usr/bin/env python3
"""Index RPM metadata matching OVAL package names; no EVR claim or install claim."""
import argparse
import gzip
import hashlib
import json
from pathlib import Path
from xml.etree import ElementTree as ET
p=argparse.ArgumentParser();p.add_argument('--pool',type=Path,required=True);p.add_argument('--primary',type=Path,required=True);p.add_argument('--base-url',required=True);p.add_argument('--output',type=Path,required=True);a=p.parse_args()
d=json.loads(a.pool.read_text());names={p['package'] for r in d['candidates'] for p in r['packages']}
local=lambda e:e.tag.rsplit('}',1)[-1]
entries={}
with gzip.open(a.primary,'rb') as stream:
 for event,e in ET.iterparse(stream,events=('end',)):
  if local(e)!='package':continue
  name=next((x.text for x in e if local(x)=='name'),None)
  if name in names:
   arch=next((x.text for x in e if local(x)=='arch'),None)
   version=next((x.attrib for x in e if local(x)=='version'),{})
   location=next((x.get('href') for x in e if local(x)=='location'),None)
   checksum=next(({'type':x.get('type'),'value':x.text} for x in e if local(x)=='checksum'),None)
   if location:
    entries.setdefault(name,[]).append({'arch':arch,'epoch':version.get('epoch'),'version':version.get('ver'),'release':version.get('rel'),'location':location,'source_url':a.base_url.rstrip('/')+'/'+location,'checksum':checksum})
  e.clear()
out={'source_primary_sha256':hashlib.sha256(a.primary.read_bytes()).hexdigest(),'base_url':a.base_url,'packages':entries}
a.output.write_text(json.dumps(out,indent=2,sort_keys=True)+'\n')
print(json.dumps({'oval_package_names':len(names),'repo_package_names':len(entries),'repo_rpm_variants':sum(map(len,entries.values()))},indent=2))
