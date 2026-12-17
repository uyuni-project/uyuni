"""Remove the disposable screenshot account through the normal Uyuni API."""

import json
import re
import ssl
import sys
import xmlrpc.client
from pathlib import Path

source = Path('/testsuite/features/support/api_test.rb').read_text()
match = re.search(r"auth\.login', login: '([^']+)', password: '([^']+)'", source)
assert match is not None, 'Lab bootstrap account definition unavailable'
login = json.loads(Path('/tmp/.xmlrpc-auth.json').read_text())['user']
api = xmlrpc.client.ServerProxy(
    'https://localhost/rpc/api', context=ssl._create_unverified_context()
)
session = None
try:
    session = api.auth.login(*match.groups())
    assert api.user.delete(session, login) == 1, 'User deletion did not succeed'
except Exception:
    sys.exit('Disposable account cleanup failed')
finally:
    if session is not None:
        api.auth.logout(session)
print('Disposable test account removed.')
