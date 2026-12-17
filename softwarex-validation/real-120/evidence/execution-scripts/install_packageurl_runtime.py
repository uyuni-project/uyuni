import hashlib
import json
import pathlib
import urllib.request
import zipfile

metadata_url = 'https://pypi.org/pypi/packageurl-python/0.10.4/json'
with urllib.request.urlopen(metadata_url) as response:
    metadata = json.load(response)
wheel = next(item for item in metadata['urls'] if item['filename'].endswith('.whl'))
with urllib.request.urlopen(wheel['url']) as response:
    data = response.read()
digest = hashlib.sha256(data).hexdigest()
assert digest == wheel['digests']['sha256']
wheel_path = pathlib.Path('/tmp') / wheel['filename']
wheel_path.write_bytes(data)
with zipfile.ZipFile(str(wheel_path)) as archive:
    for member in archive.namelist():
        if member.startswith('packageurl/'):
            archive.extract(member, '/tmp')
print(json.dumps({'project': 'packageurl-python', 'version': '0.10.4', 'wheel': wheel['filename'], 'sha256': digest, 'url': wheel['url'], 'requires_python': wheel.get('requires_python')}))
