#!/usr/bin/env python3
"""Compare saved OVAL and VEX API results for the frozen real-120 sample."""

import csv
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
cases = json.loads((ROOT / 'cves.json').read_text())['cases']
baseline = json.loads((ROOT / 'baseline/results.json').read_text())
vex = json.loads((ROOT / 'vex/results.json').read_text())
imports = json.loads((ROOT / 'vex/import/results.json').read_text())
by_base = {r['case_id']: r for r in baseline['cases']}
by_vex = {r['case_id']: r for r in vex['cases']}
by_import = {r['case_id']: r for r in imports['cases']}
assert len(cases) == len(by_base) == len(by_vex) == len(by_import) == 120

def actionable(status):
    return isinstance(status, str) and status.startswith('AFFECTED_')

comparison = []
enriched_vex = []
for case in cases:
    ident = case['case_id']
    b = by_base[ident]
    v = by_vex[ident]
    imported = by_import[ident]
    rows = imported['persisted_rows']
    row = rows[0] if len(rows) == 1 else None
    error = b['error'] or v['error'] or imported['error']
    if error:
        classification = 'ERROR'
    elif not actionable(b['status']):
        classification = 'NOT_BASELINE_VULNERABLE'
    elif v['status'] in ('NOT_AFFECTED', 'PATCHED'):
        classification = 'VEX_SUPPRESSED'
    elif actionable(v['status']):
        classification = 'VEX_RETAINED'
    else:
        classification = 'OTHER_CHANGE'
    package_match = bool(row and row['package'] == case['package'])
    platform_match = bool(row and row['cpe'] == 'cpe:/o:opensuse:leap:15.6')
    if not package_match or not platform_match:
        classification = 'ERROR'
        error = error or 'PERSISTED_RELATIONSHIP_MISMATCH'
    details = {
        'case_id': ident,
        'cve': case['cve'],
        'system_id': 1000010003,
        'package': case['package'],
        'installed_evr': case['vulnerable_evr'],
        'baseline_status': b['status'],
        'vex_status': v['status'],
        'persisted_vendor_status': row['vex_status'] if row else None,
        'package_match': package_match,
        'platform_match': platform_match,
        'fix_epoch': row['fix_epoch'] if row else None,
        'fix_version': row['fix_version'] if row else None,
        'fix_release': row['fix_release'] if row else None,
        'decision_provenance': None,
        'decision_provenance_note': 'The XML-RPC method does not expose the Java decision evidence enum.',
        'baseline_raw_path': b['raw_path'],
        'vex_raw_path': v['raw_path'],
        'baseline_timestamp_utc': b['timestamp_utc'],
        'vex_timestamp_utc': v['timestamp_utc'],
        'classification': classification,
        'error': error,
    }
    comparison.append(details)
    enriched_vex.append(dict(v, baseline_status=b['status'], persisted_vendor_status=details['persisted_vendor_status'], package_match=package_match, platform_match=platform_match, fix_epoch=details['fix_epoch'], fix_version=details['fix_version'], fix_release=details['fix_release'], decision_provenance=None))

baseline_vulnerable = sum(actionable(r['status']) for r in by_base.values())
summary = {
    'selected_cases': 120,
    'successfully_evaluated': sum(r['classification'] != 'ERROR' for r in comparison),
    'baseline_vulnerable_findings': baseline_vulnerable,
    'baseline_non_vulnerable_cases': sum(r['classification'] == 'NOT_BASELINE_VULNERABLE' for r in comparison),
    'vex_suppressed_findings': sum(r['classification'] == 'VEX_SUPPRESSED' for r in comparison),
    'vex_retained_findings': sum(r['classification'] == 'VEX_RETAINED' for r in comparison),
    'other_changes': sum(r['classification'] == 'OTHER_CHANGE' for r in comparison),
    'errors': sum(r['classification'] == 'ERROR' for r in comparison),
    'suppression_rate_percent': round(100 * sum(r['classification'] == 'VEX_SUPPRESSED' for r in comparison) / baseline_vulnerable, 4) if baseline_vulnerable else None,
    'retention_rate_percent': round(100 * sum(r['classification'] == 'VEX_RETAINED' for r in comparison) / baseline_vulnerable, 4) if baseline_vulnerable else None,
    'baseline_runtime_seconds': baseline['runtime_seconds'],
    'csaf_import_runtime_seconds': imports['runtime_seconds'],
    'vex_runtime_seconds': vex['runtime_seconds'],
}
assert sum(summary[k] for k in ('vex_suppressed_findings', 'vex_retained_findings', 'other_changes', 'errors', 'baseline_non_vulnerable_cases')) == 120

(ROOT / 'comparison').mkdir(exist_ok=True)
with open(ROOT / 'comparison/results.json', 'w') as stream:
    json.dump({'summary': summary, 'cases': comparison}, stream, indent=2)
    stream.write('\n')
with open(ROOT / 'comparison/results.csv', 'w', newline='') as stream:
    writer = csv.DictWriter(stream, fieldnames=list(comparison[0]))
    writer.writeheader()
    writer.writerows(comparison)
vex['cases'] = enriched_vex
with open(ROOT / 'vex/results.json', 'w') as stream:
    json.dump(vex, stream, indent=2)
    stream.write('\n')
with open(ROOT / 'vex/results.csv', 'w', newline='') as stream:
    writer = csv.DictWriter(stream, fieldnames=list(enriched_vex[0]))
    writer.writeheader()
    writer.writerows(enriched_vex)
print(json.dumps(summary, indent=2))
