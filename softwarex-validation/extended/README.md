# Extended battery: 120 systematic test cases (X001–X120)

This folder extends the nine-case validation of `../` with 120 synthetic test
cases, one CVE each (`CVE-2099-1001` to `CVE-2099-1120`). They run through the
same path (real CSAF parser, PostgreSQL persistence, Uyuni VEX-aware audit and
`audit.listSystemsByPatchStatusVEX`) on the same target system (`leap156-eval`,
ID `1000010002`, CPE `cpe:/o:opensuse:leap:15.6`, installed `curl`
`8.14.1-150600.4.40.1`).

The battery combines systematically the CSAF product status (`known_affected`,
`fixed`, `known_not_affected`, `under_investigation`), the relation between the
vendor fix version and the installed version (no fix, older version, older
release, equal, newer release, newer version), the scope of each statement
(installed package, package not installed, another platform) and the number of
statements per document:

| Category | Description | Cases |
| --- | --- | ---: |
| A | Single statement about the installed package | 16 |
| B | Single statement for a package that is not installed | 6 |
| C | Single statement for another platform | 6 |
| D | Installed-package statement plus a statement for a package that is not installed | 32 |
| E | Installed-package statement plus a statement for another platform | 32 |
| F | Installed-package statement plus both non-applicable statements | 16 |
| G | Ambiguous remediation (two different fix versions) | 8 |
| H | Same fix version listed twice | 4 |

`generate_extended.py` produces the fixtures and `expected-results.json`.
Expected results, including the rows that must be persisted, are derived from
the documented decision rules of the VEX-aware audit, not from running the
implementation, and were committed before execution. Cases whose expected status
is `NOT_AFFECTED` because no applicable statement exists for the installed
package (categories B and C) are marked `status_only`: the XML-RPC response does
not expose the provenance of the decision, so they are reported as `PARTIAL`, as
T7a and T7b in the base battery.

## Run

From the repository root, with the lab prepared as described in `../README.md`:

```bash
./softwarex-validation/scripts/setup_lab.sh
./softwarex-validation/scripts/run_validation.sh          # base cases T1-T7b
./softwarex-validation/extended/run_extended.sh           # extended cases X001-X120
./softwarex-validation/extended/cleanup_extended.sh
./softwarex-validation/scripts/cleanup_lab.sh
```

`run_extended.sh` prints a summary per category and writes
`actual-results.json` and the per-case evidence (persisted rows and redacted
XML-RPC requests and responses) to this folder.
