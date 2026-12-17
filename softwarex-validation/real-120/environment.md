# Pre-execution environment, 2026-12-17 UTC

- Source checkout: `69598153d5ac8d91e1659a93c496e597bd457d09` (`origin/master` at preparation time); production VEX code was not changed.
- Disposable target image: `uyuni-eval-leap156-ga:build710.3-complete`, image ID `sha256:0afce8aefcef2e7eefafac6020556e840cdbc64b9a3475feaa583ee5b4416f0a`.
- Target distribution: openSUSE Leap 15.6, x86_64; parser platform CPE `cpe:/o:opensuse:leap:15.6`.
- Uyuni system ID: not assigned; scanner experiment has not started.
- RPM in disposable image: 4.14.3. Zypper: 1.14.71. Host Python used for source/parser checks: 3.13, with `packageurl-python` 0.17.6 and `psycopg2-binary` 2.9.13 installed in an isolated temporary dependency directory.
- OVAL snapshot: official `opensuse.leap.15.6.xml.gz`, retrieved 2026-10-08, SHA-256 `e4996dfd0000593507f89c025786c55bc01c8fee232552f9fbf2d33eb8180a67`.
- SUSE CSAF archive snapshot: retrieved 2026-09-09, SHA-256 `34087145d329f648ab1b78b455be8423ba69fedf88100eb7377de76dc4da5260`; selected document hashes are in `input-manifest.json`.
- Official Leap 15.6 base OSS repository: metadata snapshot in `input/repository/`; primary metadata SHA-256 `ac2d9610fdae504b795cd3e20cd2be6146d3ce4f857be67db2b92e3c32187fea`.
- Uyuni server, PostgreSQL version, Java version, registration state, and final package inventory: to be recorded when the baseline/VEX experiment is executed.

## Execution environment, 2026-12-17 UTC

- Frozen execution commit: `a9534974d00351dc2423fde805c4b07d54d8b5f9`. Committed and working `cves.json` SHA-256: `9c3344c479c64f799c0adebf22b32a4fd4b0060235821626ae069bfe95d01437`. The original pre-execution notes above are retained as frozen context; this section records observations.
- Target: disposable `uyuni-eval-leap156-ga` container, hostname `leap156-ga-eval`, registered Uyuni system ID `1000010003`, openSUSE Leap 15.6 x86_64, CPE `cpe:/o:opensuse:leap:15.6`. Salt key `leap156-ga-eval` was accepted and `salt leap156-ga-eval test.ping` returned true. Package inventory came from the target RPM database and was refreshed in Uyuni with `system.schedulePackageRefresh` action 54. Before: 369 packages, SHA-256 `6cc56cab902c4ec7ddeb2592e6c67ea4eaa658f7075534b901a5023a24884a49`; after: 715 packages, SHA-256 `bcb32847361828a21549ec502b684af2a6cda5e0545ec4d2b106c6d7cfd421d6`.
- Disposable Uyuni server image: `ghcr.io/uyuni-project/uyuni/ci-test-server-all-in-one-dev@sha256:8df6afe8a2cf2c02f09dd27c18cf7f97826c32a635e143d45c320ed13fd5ffc9`. Installed server packages: `spacewalk-java-lib-5.2.14-241000.2.1.uyuni5.noarch`, `spacewalk-backend-server-5.2.7-241000.2.1.uyuni5.noarch`. Java: OpenJDK `21.0.9+10-suse-1500-x8664`. Current checkout's VEX classes and XML query resources were compiled and overlaid in this disposable server; the production Git source was not changed.
- PostgreSQL: `18.4` on x86_64-suse-linux-gnu. Server Python: `3.6.15`. Runtime `packageurl-python` `0.10.4` wheel, SHA-256 `bf8a1ffe755634776f6563904d792fb0aa13b377fc86115c36fe17f69b6e59db`, from `https://files.pythonhosted.org/packages/c8/1a/bbe90b213ed5f22bf09a59a633bd4a58b0034df819f1eedd432618f947bf/packageurl_python-0.10.4-py3-none-any.whl`; this package was extracted only in the temporary server runtime. Uyuni parser source was copied unchanged from the execution commit.
- Source feed dates and checksums remain as recorded above and in `input-manifest.json`; no feed or frozen input was replaced for execution. The 19 exact RPM digests rechecked during execution are in `evidence/rpm-sha256-verified.txt`.
- The Uyuni server, database, and target are local disposable validation containers. The server and target may retain state after the run for inspection; cleanup is documented in `evidence/run-notes.md`.
