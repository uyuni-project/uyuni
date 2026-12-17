# Representative observed cases

These are cases in the frozen 120-CVE sample. Each raw file is the decoded response returned by the named Uyuni XML-RPC method during the final pass. The full 120-case responses are under `baseline/raw/` and `vex/raw/`; `database/baseline-oval-rows.csv` records the installed package and OVAL comparison, and `vex/import/results.json` records parser and persisted annotation results for every case.

| Case | CVE | Package | OVAL baseline | Persisted VEX | VEX-aware result | Classification | Raw API evidence |
| --- | --- | --- | --- | --- | --- | --- | --- |
| R001 | CVE-2025-38612 | kernel-source-azure | AFFECTED_PATCH_UNAVAILABLE_IN_UYUNI | NOT_AFFECTED | NOT_AFFECTED | VEX_SUPPRESSED | [baseline](../baseline/raw/R001.json), [VEX](../vex/raw/R001.json) |
| R005 | CVE-2025-38591 | kernel-source-azure | AFFECTED_PATCH_UNAVAILABLE_IN_UYUNI | AFFECTED | AFFECTED_PATCH_UNAVAILABLE | VEX_RETAINED | [baseline](../baseline/raw/R005.json), [VEX](../vex/raw/R005.json) |
| R007 | CVE-2026-28420 | gvim | AFFECTED_PATCH_UNAVAILABLE_IN_UYUNI | AFFECTED | AFFECTED_PATCH_UNAVAILABLE | VEX_RETAINED | [baseline](../baseline/raw/R007.json), [VEX](../vex/raw/R007.json) |

The frozen sample produced no `PATCHED` or ambiguous/provenance-related API result, so no such representative case can be supplied from this experiment. The XML-RPC endpoint does not expose the Java decision evidence enum; `comparison/results.json` records this limit for each case.
