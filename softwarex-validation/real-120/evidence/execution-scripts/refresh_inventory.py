import json
import ssl
import xmlrpc.client
import datetime

with open('/tmp/.xmlrpc-auth.json') as stream:
    auth = json.load(stream)
api = xmlrpc.client.ServerProxy('https://localhost/rpc/api', context=ssl._create_unverified_context(), allow_none=True)
session = api.auth.login(auth['user'], auth['password'])
try:
    action_id = api.system.schedulePackageRefresh(session, 1000010003, xmlrpc.client.DateTime(datetime.datetime.utcnow()))
    print('action_id', action_id)
finally:
    api.auth.logout(session)
