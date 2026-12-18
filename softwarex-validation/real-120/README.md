# Real 120-CVE openSUSE Leap 15.6 experiment

This is a reproducible 120-CVE evaluation using real public CVEs, official openSUSE Leap 15.6 OVAL data, genuine package versions from the official repository, and real SUSE CSAF/VEX documents. It replaces the historical synthetic/controlled 120-case battery whose complete original inputs were not preserved.

## Objective and sample

The comparison evaluates the Uyuni OVAL baseline against the VEX-aware audit on the same prepared target state after ingestion of the preserved SUSE CSAF/VEX documents. Suppression is measured only among actual baseline actionable/vulnerable findings.

The frozen source intersection contains 6,430 CVEs with both OVAL and CSAF documents; 890 of them have OVAL package criteria. Official Leap 15.6 OSS primary metadata yields 847 CVEs with a genuine x86_64 or noarch RPM EVR strictly below the corresponding OVAL threshold. The current Uyuni `CSAFParser._split_product_reference` and `Vulnerability.set_status` logic reduces this set to 159 CVEs with an exact Leap 15.6 package relationship and a status supported by the implementation (`known_affected`, `known_not_affected`, `fixed`, or `under_investigation`). Prefix-only relationships, such as `kernel-source` versus `kernel-source-azure`, do not qualify.

For each qualifying CVE, the package/RPM combination is chosen by preferring x86_64 over noarch, then the highest vulnerable RPM EVR under RPM comparison, followed by package name and RPM filename in ascending order. The candidates are sorted by `SHA256("softwarex-real-120-leap156-v1:" + CVE_ID)`, then by CVE ID, and the first 120 are selected. No scanner result or VEX suppression outcome was inspected during selection. `cves.json`, `cves.csv`, `eligible-candidates.json`, `excluded-candidates.json`, and `replacement-audit.json` record the final selection and the change from the earlier provisional sample.

## Source provenance

`input-manifest.json` records upstream URLs, retrieval dates, and SHA-256 values. `input/oval/` contains the original Leap 15.6 OVAL gzip. `input/csaf/` contains exactly the selected 120 original SUSE CSAF/VEX documents, with hashes matching the frozen archive inventory. `input/repository/` contains the original official OSS `repomd.xml` and primary metadata.

`rpm-candidate-matches.json` was produced with librpm `rpm.labelCompare`, while `parser-qualified-rpm-matches.json` records the exact parser relationship filter. `scripts/verify_selection.py` independently checks the final hash order and RPM choice using librpm. `eligibility-source-audit.json` records checks against the original OVAL data, CSAF/VEX documents, and the actual Uyuni CSAF parser without database writes.

## Target state and package preparation

The experiment was executed on a disposable x86_64 openSUSE Leap 15.6 system registered in Uyuni as system ID `1000010003`. The selected dataset requires 19 distinct genuine vulnerable RPMs.

All 19 RPMs were downloaded to a local evaluation cache, matched their official repository SHA-512 digests, and passed RPM header name, EVR, and architecture inspection. Each package also passed a Zypper dependency dry-run in a disposable Leap 15.6 GA image using the official base OSS repository.

The exact vulnerable package versions were then installed on the disposable target and the resulting package inventory was recorded before running the comparison.

From the repository root, the selected RPMs can be downloaded and verified with:

```bash
./softwarex-validation/real-120/scripts/download_selected_rpms.sh CACHE_DIRECTORY
python3 ./softwarex-validation/real-120/scripts/inspect_rpms.py CACHE_DIRECTORY
```

Inside a disposable Leap 15.6 target with the official OSS repository configured, the target state can be checked and prepared with:

```bash
./softwarex-validation/real-120/scripts/prepare_target.sh S001 CACHE_DIRECTORY
./softwarex-validation/real-120/scripts/prepare_target.sh S001 CACHE_DIRECTORY --apply
rpm -qa --qf '%{NAME} %{EPOCHNUM}:%{VERSION}-%{RELEASE} %{ARCH}\n'
```

The repository configuration, RPM operations, package inventory, registration information, and assigned Uyuni system ID were recorded as execution evidence.

## Observed execution and results

The same prepared target state and the same frozen set of 120 CVEs were used for both audit paths.

The Uyuni OVAL-based audit was executed first. All 120 selected cases were reported as vulnerable, which is consistent with the deliberate preparation of the target using package versions satisfying the corresponding OVAL vulnerability criteria.

The 120 corresponding SUSE CSAF/VEX documents were then imported through the Uyuni VEX ingestion path. The VEX-aware endpoint was subsequently executed for the same 120 CVEs on the same target state.

The observed results were:

- 120 CVEs evaluated;
- 120 OVAL vulnerable findings;
- 69 findings suppressed by the VEX-aware audit;
- 51 findings retained;
- 0 other status changes;
- 0 execution errors;
- 57.5% suppression relative to the OVAL baseline;
- 42.5% retention relative to the OVAL baseline.

The OVAL baseline completed in 12.006 seconds. Importing the 120 CSAF/VEX documents took 106.070 seconds, and the VEX-aware audit completed in 13.939 seconds.

For each case, the baseline and VEX-aware raw responses were preserved and compared. Baseline vulnerable findings were classified as `VEX_SUPPRESSED`, `VEX_RETAINED`, `OTHER_CHANGE`, or `ERROR`.

The suppression percentage measures the difference between the two audit paths on this controlled sample. It is not an independently verified false-positive rate and should not be interpreted as an estimate for production fleets.

## Verification and limits

`eligibility-audit.json` reports 120/120 for real CVEs, OVAL definitions, package-level OVAL criteria, genuine vulnerable RPMs, real CSAF/VEX documents, exact Leap 15.6 package relationships, parser-supported statuses, and dependency dry-runs.

To reproduce the source and parser checks, install `scripts/requirements-verify.txt` in an isolated Python environment and run:

```bash
python3 ./softwarex-validation/real-120/scripts/verify_source_eligibility.py
```

The final selection can be checked in a Leap environment with the Python `rpm` binding using:

```bash
python3 ./softwarex-validation/real-120/scripts/verify_selection.py
```

The complete execution evidence includes the package inventory before and after preparation, the OVAL baseline responses, the CSAF/VEX import results, the VEX-aware responses, relevant database evidence, timings, and the per-CVE comparison.

The target was deliberately prepared with vulnerable package versions so that all selected OVAL criteria matched. Therefore, the observed 120/120 OVAL result is a consequence of the experiment design and is not a measurement of OVAL detection accuracy.

The vendor VEX statements were used as input to the VEX-aware audit but were not independently validated for real-world exploitability on the host. Consequently, the observed 57.5% suppression rate describes the behaviour of the two audit paths on this controlled sample, not the prevalence of false positives in production environments.

## Cleanup

After the experiment, the disposable target/container and local RPM cache can be removed once the execution evidence has been preserved. The committed input definition, source documents, recorded results, and reproducibility artefacts should be retained.
