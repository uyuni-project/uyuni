# Interpretation and limits of the observed run

The frozen sample comprised 120 real CVEs and 19 exact official Leap 15.6 RPMs on one disposable Uyuni-managed target. Uyuni's OVAL-only XML-RPC method returned a vulnerable status for all 120. After the unchanged repository CSAF parser persisted the frozen SUSE documents, the VEX-aware method returned `NOT_AFFECTED` for 69 and `AFFECTED_PATCH_UNAVAILABLE` for 51. The comparison therefore classifies 69 baseline findings as suppressed and 51 as retained: 57.5% and 42.5% of the 120 observed baseline vulnerable findings. The values come from the two saved API passes, not solely from VEX status counts.

The result is suitable as a controlled, reproducible real-CVE replacement for the historical synthetic battery if the manuscript describes the deliberate vulnerable package state and the selected Leap 15.6 sample. It is not a prevalence, false-positive, or accuracy estimate for production systems. The historical 70/50 numbers are not directly comparable to this newly selected dataset.

Execution limits:

- The disposable server ran Java classes and query resources compiled and overlaid from frozen Git commit `a9534974d00351dc2423fde805c4b07d54d8b5f9`; this validated the source path, not an installed release RPM.
- The lab database already contained official Leap 15.6 OVAL data. The 120 database fix thresholds matched the preserved OVAL input and all 120 installed-package comparisons were affected; the current run did not re-import OVAL from an empty database.
- The target was deliberately prepared with vulnerable package versions, including development/source packages, rather than sampled from an ordinary fleet.
- The frozen CSAF documents were checksum verified and parsed by Uyuni. They were not independently validated against the full CSAF schema during this execution.
- One selected CVE had a pre-existing VEX annotation in the retained lab database. The baseline method used OVAL only; the frozen document was parsed and persisted again during the VEX phase. That row was retained during cleanup because its full pre-import state had not been snapshotted.
- The sample produced no `PATCHED` or ambiguous/provenance-related status, and the XML-RPC endpoint does not expose its internal Java evidence enum. No such evidence was fabricated.
- CPU and memory averages were not captured reliably.
