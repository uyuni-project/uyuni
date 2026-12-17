#!/usr/bin/env python3
"""Verify local RPM headers against the frozen repository manifest."""
import hashlib,json,struct,sys
from pathlib import Path
root=Path(__file__).resolve().parents[1]
cache=Path(sys.argv[1]) if len(sys.argv)>1 else Path('/tmp')
manifest=Path(sys.argv[2]) if len(sys.argv)>2 else root/'rpms/manifest.json';data=json.loads(manifest.read_text())
def header(raw,offset):
 if raw[offset:offset+4]!=b'\x8e\xad\xe8\x01':raise ValueError('bad RPM header magic')
 n,size=struct.unpack_from('>II',raw,offset+8);end=offset+16+16*n+size
 if end>len(raw):raise ValueError('truncated RPM header')
 tags={}
 for i in range(n):
  tag,kind,at,count=struct.unpack_from('>IIII',raw,offset+16+16*i)
  if tag in (1000,1001,1002,1003,1022):
   pos=offset+16+16*n+at
   if kind==6:tags[tag]=raw[pos:raw.index(b'\0',pos)].decode()
   elif kind==4:tags[tag]=str(struct.unpack_from('>I',raw,pos)[0])
 return tags,end
for x in data['rpms']:
 p=cache/x['filename']
 if not p.exists():p=cache/('uyuni-real120-'+x['filename'])
 if not p.exists():continue
 raw=p.read_bytes()
 try:
  if raw[:4]!=b'\xed\xab\xee\xdb':raise ValueError('bad RPM lead')
  _,end=header(raw,96);tags,_=header(raw,(end+7)&~7)
  observed={'name':tags.get(1000),'version':tags.get(1001),'release':tags.get(1002),'epoch':tags.get(1003,'0'),'architecture':tags.get(1022)}
  evr=observed['epoch']+':'+observed['version']+'-'+observed['release']
  if observed['name']!=x['package'] or observed['architecture']!=x['architecture'] or evr!=x['evr']:raise ValueError('RPM header NEVRA differs from repository metadata')
  x['rpm_metadata_inspected']=True;x['header_nevra']=observed
 except Exception as e:x['rpm_metadata_inspected']=False;x['header_error']=str(e)
manifest.write_text(json.dumps(data,sort_keys=True,indent=2)+'\n')
print({'metadata_inspected':sum(x['rpm_metadata_inspected'] for x in data['rpms']),'download_missing':sum(not (cache/x['filename']).exists() and not (cache/('uyuni-real120-'+x['filename'])).exists() for x in data['rpms']),'errors':[(x['filename'],x.get('header_error')) for x in data['rpms'] if x.get('header_error')]})
