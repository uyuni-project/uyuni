import datetime
import hashlib
import json
import logging
import os
import time

# The repository's database manager logs the database password at INFO.
# Silence that logger before importing or instantiating the production parser.
logging.disable(logging.CRITICAL)
from vex.parser.csaf_parser import CSAFParser
from vex.persistence.vex_persistence import VEXDatabaseManager

cases = json.load(open('/tmp/real120-cves.json', encoding='utf-8'))['cases']
started = datetime.datetime.utcnow().isoformat() + 'Z'
start_clock = time.monotonic()
records = []

def relevant_rows(cve, package):
    manager = VEXDatabaseManager()
    manager.connect()
    try:
        with manager.conn.cursor() as cursor:
            cursor.execute('''
                SELECT c.name, p.cpe, pn.name, a.vex_status,
                       (a.fix_version).epoch, (a.fix_version).version,
                       (a.fix_version).release, (a.fix_version).type
                FROM suseVEXAnnotations a
                JOIN rhnCve c ON c.id = a.cve_id
                JOIN suseOVALPlatform p ON p.id = a.platform_id
                JOIN rhnPackageName pn ON pn.id = a.package_name
                WHERE c.name = %s AND p.cpe = %s AND pn.name = %s
                ORDER BY p.cpe, pn.name
            ''', (cve, 'cpe:/o:opensuse:leap:15.6', package))
            keys = ('cve', 'cpe', 'package', 'vex_status', 'fix_epoch', 'fix_version', 'fix_release', 'fix_type')
            return [dict(zip(keys, row)) for row in cursor.fetchall()]
    finally:
        manager.close()

for case in cases:
    stamp = datetime.datetime.utcnow().isoformat() + 'Z'
    filename = os.path.basename(case['csaf_document_path'])
    source = os.path.join('/tmp/real120-csaf', filename)
    record = {
        'case_id': case['case_id'], 'cve': case['cve'], 'package': case['package'],
        'csaf_document': filename, 'csaf_sha256': None, 'timestamp_utc': stamp,
        'parser_success': False, 'persisted_rows': [], 'error': None,
    }
    try:
        with open(source, 'rb') as stream:
            data = stream.read()
        digest = hashlib.sha256(data).hexdigest()
        record['csaf_sha256'] = digest
        if digest != case['csaf_document_sha256']:
            raise ValueError('CSAF_SHA256_MISMATCH')
        parser = CSAFParser()
        parser.parse(source)
        vulns = parser.get_vulnerabilities()
        if not any(vuln.get_id() == case['cve'] for vuln in vulns):
            raise ValueError('CVE_NOT_PARSED')
        record['parser_success'] = True
        parser.persist_data()
        record['persisted_rows'] = relevant_rows(case['cve'], case['package'])
        if len(record['persisted_rows']) != 1:
            raise ValueError('RELEVANT_PERSISTED_ROW_COUNT_' + str(len(record['persisted_rows'])))
    except Exception as exc:
        record['error'] = type(exc).__name__ + ': ' + str(exc)
    records.append(record)
    with open('/tmp/real120-csaf-import-results.json', 'w', encoding='utf-8') as stream:
        json.dump({'started_utc': started, 'cases': records}, stream, indent=2, ensure_ascii=False)
        stream.write('\n')

out = {'started_utc': started, 'ended_utc': datetime.datetime.utcnow().isoformat() + 'Z', 'runtime_seconds': round(time.monotonic() - start_clock, 3), 'cases': records}
with open('/tmp/real120-csaf-import-results.json', 'w', encoding='utf-8') as stream:
    json.dump(out, stream, indent=2, ensure_ascii=False)
    stream.write('\n')
print('csaf_import_cases', len(records), 'parser_success', sum(x['parser_success'] for x in records), 'relevant_rows', sum(len(x['persisted_rows']) == 1 for x in records), 'errors', sum(bool(x['error']) for x in records), 'runtime_seconds', out['runtime_seconds'])
