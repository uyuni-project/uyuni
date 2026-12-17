# Real 120-CVE openSUSE Leap 15.6 experiment: frozen input definition

This is one newly constructed, reproducible 120-CVE evaluation using real public CVEs, official Leap 15.6 OVAL, genuine official repository RPMs, and real SUSE CSAF/VEX documents. It replaces the historical synthetic/controlled 120-case battery whose complete original inputs were not preserved. No baseline scan, CSAF import, VEX scan, or suppression calculation has been performed for this dataset.

## Objective and sample

The planned comparison is Uyuni OVAL baseline versus the same Uyuni target state after ingestion of the preserved SUSE CSAF documents. Suppression will be measured only among actual baseline actionable/vulnerable findings, never as `NOT_AFFECTED / 120` without a baseline comparison.

The frozen source intersection has 6,430 CVEs with OVAL and CSAF documents; 890 have OVAL package criteria. Official Leap 15.6 OSS primary metadata yields 847 CVEs with a genuine x86_64/noarch RPM EVR strictly below the OVAL threshold. The current Uyuni `CSAFParser._split_product_reference` and `Vulnerability.set_status` reduce that to 159 CVEs with an **exact** Leap 15.6 package relationship and a status the parser actually stores (`known_affected`, `known_not_affected`, `fixed`, or `under_investigation`). A prefix relation such as `kernel-source` versus `kernel-source-azure` does not qualify.

For each qualifying CVE, the package/RPM combination is chosen by x86_64 before noarch, then highest vulnerable RPM EVR under RPM comparison, then package name and RPM filename ascending. The candidates are sorted by `SHA256("softwarex-real-120-leap156-v1:" + CVE_ID)`, then CVE ID; the first 120 are selected. No scanner result or VEX suppression outcome was inspected to select them. `cves.json`, `cves.csv`, `eligible-candidates.json`, `excluded-candidates.json`, and `replacement-audit.json` record the final selection and the change from the earlier provisional sample.

## Source provenance

`input-manifest.json` records upstream URLs, retrieval dates, and SHA-256 values. `input/oval/` contains the original Leap 15.6 OVAL gzip. `input/csaf/` contains exactly the selected 120 original SUSE CSAF documents; each hash matches the frozen archive inventory. `input/repository/` contains the original official OSS `repomd.xml` and primary metadata. `rpm-candidate-matches.json` was produced with librpm `rpm.labelCompare`; `parser-qualified-rpm-matches.json` records the exact parser relationship filter. `scripts/verify_selection.py` independently checks the final hash order and RPM choice with librpm. `eligibility-source-audit.json` records checks against the original OVAL, CSAF, and the actual Uyuni CSAF parser without database writes.

## Target state and package preparation

The intended target is a disposable x86_64 openSUSE Leap 15.6 system, represented by state `S001` in `targets/target-states.json`. Its Uyuni system ID and final package inventory will be recorded after the target is created. The 120 cases require 19 distinct genuine RPMs. All 19 were downloaded to a local evaluation cache, matched their official repository SHA-512 digests, and passed RPM header name/EVR/architecture inspection. Each passed a Zypper dependency dry-run in a disposable Leap 15.6 GA image using the official base OSS repository. A combined dry-run for all 19 RPMs exited zero, with 458 total packages in the proposed transaction. `targets/dry-run-official-base.tsv`, `rpms/manifest.json`, and `eligibility-audit.json` record the checks.

From the repository root, download the selected RPMs to a local cache and verify them:

```bash
./softwarex-validation/real-120/scripts/download_selected_rpms.sh CACHE_DIRECTORY
python3 ./softwarex-validation/real-120/scripts/inspect_rpms.py CACHE_DIRECTORY
```

Inside a disposable Leap 15.6 target with the official OSS repository configured, run the dry-run, then prepare the target after this definition has been committed:

```bash
./softwarex-validation/real-120/scripts/prepare_target.sh S001 CACHE_DIRECTORY
./softwarex-validation/real-120/scripts/prepare_target.sh S001 CACHE_DIRECTORY --apply
rpm -qa --qf '%{NAME} %{EPOCHNUM}:%{VERSION}-%{RELEASE} %{ARCH}\n'
```

Record the repository configuration, RPM operations, package inventory, registration, and assigned Uyuni system ID before executing the comparison.

## Planned baseline, VEX run, and metrics

Run the real Uyuni OVAL path on the prepared state, preserving each raw CVE response. Import the selected CSAF documents through the current Uyuni parser/persistence path; preserve parser logs and relevant database rows. Run the VEX-aware endpoint on the same state and preserve each raw response. Compare per-CVE baseline and VEX-aware outcomes. Classify baseline actionable findings as `VEX_SUPPRESSED`, `VEX_RETAINED`, `OTHER_CHANGE`, or `ERROR`; baseline non-vulnerable cases remain outside the suppression denominator. Runtime and resource measurements should be recorded with the final execution. No observed results exist in this bundle yet.

## Verification and limits

`eligibility-audit.json` reports 120/120 for real CVEs, OVAL definitions, package OVAL criteria, genuine vulnerable RPMs, real CSAF documents, exact Leap 15.6 package relationships, parser-supported statuses, and dependency dry-runs. To reproduce the source and parser checks, install `scripts/requirements-verify.txt` in an isolated Python environment and run `scripts/verify_source_eligibility.py`. Run `scripts/verify_selection.py` in a Leap environment with the Python `rpm` binding. `scripts/finalize_preexecution.py` fails if any of the eight eligibility counts is below 120. This is a pre-execution definition ready for a freeze commit. A solver dry-run does not prove that the full transaction will install without file conflicts: the 458 dependency RPMs were not downloaded for a full file-conflict check. Actual OVAL baseline findings and VEX decisions remain to be measured. Results from a deliberately vulnerable disposable target will not estimate general deployment accuracy.

## Cleanup

Remove the disposable target/container and local RPM cache after final evidence has been preserved. Do not remove the committed input definition or original source documents.
