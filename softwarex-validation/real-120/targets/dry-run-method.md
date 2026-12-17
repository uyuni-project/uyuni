# Leap 15.6 dependency dry-run, 2026-12-17

The sample was fixed by the hash rule before this check. All 19 distinct selected RPMs matched their official base OSS SHA-512 metadata and their header name, EVR, and architecture. The disposable target image was `uyuni-eval-leap156-ga:build710.3-complete`, with Leap 15.6 GA DVD metadata and the official Leap 15.6 base OSS repository at `http://mirrors.nju.edu.cn/opensuse/distribution/leap/15.6/repo/oss/`. The public repository index and RPM manifest use the corresponding HTTPS source URLs. The GA image and repository metadata signing key had expired by execution date; `--no-gpg-checks` was used only for the ephemeral Zypper dry-run, while the RPM bytes were separately verified against official repository checksums.

Each selected RPM was passed to:

```bash
zypper --non-interactive --no-gpg-checks install --dry-run --oldpackage --no-recommends /cache/uyuni-real120-FILENAME.rpm
```

All 19 returned exit code 0; exact per-RPM results are in `dry-run-official-base.tsv`. A combined dry-run with all 19 RPMs also returned exit code 0. Zypper proposed 458 packages in the combined transaction, with 754.9 MiB download and 4.7 GiB additional installed space. Zypper warned that file conflicts for the 458 undownloaded dependency RPMs could not be checked. No RPM was installed and no OVAL or VEX evaluation was run.

Earlier offline dry-runs used an incomplete local view of the OSS repository and are retained under `../evidence/preparation-attempts/`. The final eligibility assessment uses the official online base OSS repository.
