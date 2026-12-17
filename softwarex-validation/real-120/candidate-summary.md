# Deterministic candidate summary

- Official Leap 15.6 OVAL and frozen SUSE CSAF intersection: 6,430 CVEs.
- Relevant OVAL package criteria: 890 CVEs.
- Strict vulnerable RPM EVR in official base OSS metadata: 847 CVEs.
- Exact Leap 15.6 package relationship with a status persisted by the current Uyuni parser: 159 CVEs.
- First 120 by the fixed selection hash: 120 real CVEs, 19 packages/RPMs, one compatible target state.
- Source and parser eligibility checks: 120/120.
- Genuine RPM checksum/header checks and individual plus combined Zypper dependency dry-runs: 120/120 cases.
- Candidates skipped within the 159-case eligible hash order: zero.
- CVEs replaced from the earlier provisional sample: 99; that sample used a permissive package-prefix match and was never frozen.

No OVAL baseline, VEX import, or suppression outcome was inspected or produced.
