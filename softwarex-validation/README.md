# SoftwareX validation bundle for Uyuni-VEX

## Objective and provenance

This bundle documents a controlled, synthetic end-to-end check of CSAF/VEX
ingestion through the real parser, PostgreSQL persistence, Uyuni audit code,
and `audit.listSystemsByPatchStatusVEX(session_key, cve_id)`. The tested source
commit is `9027c0c3a59995aaf2154dea66e4b17829c076d0`; the recorded final
nine-case run took place on 2026-12-14. The predefined
[expected-results.json](expected-results.json) has SHA-256
`8d8ccedaca2b819a7da8f772ccd572970eb43f1bf053f5523fe83e3b3351a782`.

The target was `leap156-eval` (system ID `1000010002`), CPE
`cpe:/o:opensuse:leap:15.6`, with installed RPM `curl` EVR
`8.14.1-150600.4.40.1`. See [environment.md](environment.md) for deployment
details and prerequisites.

## Recorded results

The final run completed **9 cases: 7 PASS, 0 FAIL, 2 PARTIAL**.
`PASS` means the persisted database state and real XML-RPC result matched the
predefined expectation. `PARTIAL` means the reported status matched, but the
XML-RPC response did not expose enough provenance to establish the stronger
no-suppression criterion.

| Case | Synthetic CSAF/VEX condition | Persisted status | Expected XML-RPC | Observed XML-RPC | Result |
| --- | --- | --- | --- | --- | --- |
| T1 | `known_not_affected`, matching curl and CPE | `NOT_AFFECTED`, no fix | `NOT_AFFECTED` | `NOT_AFFECTED` | PASS |
| T2 | `known_affected`, fix 8.14.2 above installed EVR | `AFFECTED`, fix 8.14.2 | `AFFECTED_PATCH_UNAVAILABLE` | `AFFECTED_PATCH_UNAVAILABLE` | PASS |
| T3 | `known_affected`, no fix version | `AFFECTED`, no fix | `AFFECTED_PATCH_UNAVAILABLE` | `AFFECTED_PATCH_UNAVAILABLE` | PASS |
| T4a | `fixed`, installed below fix 8.14.2 | `PATCHED`, fix 8.14.2 | `AFFECTED_PATCH_UNAVAILABLE` | `AFFECTED_PATCH_UNAVAILABLE` | PASS |
| T4b | `fixed`, installed above fix 8.14.0 | `PATCHED`, fix 8.14.0 | `PATCHED` | `PATCHED` | PASS |
| T5 | `under_investigation`, matching curl and CPE | `UNDER_INVESTIGATION`, no fix | `AFFECTED_PATCH_UNAVAILABLE` | `AFFECTED_PATCH_UNAVAILABLE` | PASS |
| T6 | No synthetic annotation or CSAF document | No row | XML-RPC fault 3000 | XML-RPC fault 3000 | PASS |
| T7a | `known_not_affected` for an absent control package | `NOT_AFFECTED`, other package | `NOT_AFFECTED` status | `NOT_AFFECTED` | PARTIAL |
| T7b | `known_not_affected` for Leap 15.5 | `NOT_AFFECTED`, other CPE | `NOT_AFFECTED` status | `NOT_AFFECTED` | PARTIAL |

T6 returns fault 3000, “CVE identifier not found”, because no annotation
exists. **This is not evidence of an OVAL fallback.** T7a and T7b are PARTIAL
because the XML-RPC response exposes the final `patch_status` but not the
provenance of the `NOT_AFFECTED` decision. The endpoint alone cannot show
whether unrelated annotations suppressed a finding from another audit source.

The [actual-results.json](actual-results.json) records every case. The
[fixtures](fixtures/) contain the eight CSAF documents; T6 intentionally has
none. [PostgreSQL evidence](evidence/postgres/) includes the per-case persisted
rows, preflight, independent inserted-row query, and cleanup verification.
[XML-RPC evidence](evidence/xmlrpc/) includes the raw responses, parsed JSON,
and requests with session keys replaced by `REDACTED_SESSION_KEY`. The
[screenshots](screenshots/) are renderings of captured real-run evidence; they
are not photographs of a live terminal.

## Reproduce from a fresh checkout

Run these commands from the repository root, after satisfying the lab
prerequisites in [environment.md](environment.md):

```bash
./softwarex-validation/scripts/setup_lab.sh
./softwarex-validation/scripts/run_validation.sh
./softwarex-validation/scripts/xmlrpc_case.sh T1
./softwarex-validation/scripts/xmlrpc_case.sh T3
./softwarex-validation/scripts/cleanup_lab.sh
```

`setup_lab.sh` builds a disposable server from the existing lab volumes,
deploys classes and resources compiled from the tested source, and creates a
dedicated local account through Uyuni's normal XML-RPC user API. The generated
account file remains in `/tmp/uyuni-vex-softwarex/tmp/` with mode 0600; no
credential is saved in this bundle. `run_validation.sh` ingests the synthetic
fixtures and verifies PostgreSQL and XML-RPC. Fresh-run evidence is written to
`/tmp/uyuni-vex-softwarex/tmp/evidence/`, preserving the historical evidence
in this directory. The two screenshot helpers log in, call the real endpoint,
print the CVE and full returned object list as readable JSON, and log out.
Run cleanup only after collecting any desired fresh-run evidence.

## Limits

The final run used the real parser, PostgreSQL, audit implementation, and
XML-RPC endpoint in a disposable Uyuni lab. Its original installed `rhn.jar`
lacked the VEX method and datasource registration, so the tested commit's
seven Java classes and two datasource XML resources were compiled and overlaid
in the disposable webapp. This validates that source path in the lab, not an
installed RPM. The CPE-only fixtures did not exercise PURL parsing; the lab
image lacked `packageurl-python`, so a guard in
`scripts/packageurl.py` would fail if PURL processing were attempted. No
independent CSAF schema validation or accuracy estimate was performed.
