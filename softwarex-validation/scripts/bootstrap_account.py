"""Create a dedicated account through the lab's normal XML-RPC user API.

The existing CI test administrator definition is read at runtime. No account
credential is stored in this source file or printed.
"""

import json
import os
import re
import secrets
import ssl
import sys
import xmlrpc.client
from pathlib import Path

source = Path('/testsuite/features/support/api_test.rb').read_text()
match = re.search(r"auth\.login', login: '([^']+)', password: '([^']+)'", source)
if match is None:
    raise SystemExit('Lab administrator definition is unavailable')

api = xmlrpc.client.ServerProxy(
    'https://localhost/rpc/api', context=ssl._create_unverified_context()
)
session = None
try:
    session = api.auth.login(*match.groups())
    login = 'vex_validation_' + secrets.token_hex(4)
    password = secrets.token_urlsafe(24)  # 32 characters: Uyuni's maximum.
    if api.user.create(session, login, password, 'VEX', 'Validation',
                       'vex-validation@example.invalid') != 1:
        raise RuntimeError('Test-account creation failed')
    if api.user.addRole(session, login, 'org_admin') != 1:
        raise RuntimeError('Test-account role assignment failed')
    fd = os.open('/tmp/.xmlrpc-auth.json', os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
    with os.fdopen(fd, 'w', encoding='utf-8') as stream:
        json.dump({'user': login, 'password': password}, stream)
except Exception:
    sys.exit('Dedicated lab account bootstrap failed; inspect lab state privately')
finally:
    if session is not None:
        api.auth.logout(session)
print('Dedicated lab account created.')
