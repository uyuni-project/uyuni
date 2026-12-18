# Uyuni-VEX

Uyuni-VEX extends the Uyuni vulnerability management platform with support for Vulnerability Exploitability eXchange (VEX) information distributed through CSAF documents.

The extension complements Uyuni's existing OVAL-based vulnerability assessment with vendor-provided exploitability information. It allows a managed system to be evaluated not only according to the installed package version, but also according to the status published by the software vendor for a particular CVE, platform, and package.

The implementation has been developed for integration into Uyuni and is currently maintained in this repository.

## Overview

Traditional OVAL-based vulnerability assessment determines whether an installed package version satisfies the conditions defined by a security advisory. This approach is useful for identifying potentially vulnerable software, but it does not express whether the vulnerable code is actually applicable to a particular product or configuration.

CSAF/VEX documents add this information through product status statements such as:

- `known_affected`
- `known_not_affected`
- `fixed`
- `under_investigation`

Uyuni-VEX imports these statements into Uyuni and makes them available to a VEX-aware vulnerability audit.

The existing OVAL audit remains unchanged. VEX-aware auditing is provided as an additional mechanism.

## Architecture

Uyuni-VEX consists of two main parts:

1. a Python-based VEX ingestion pipeline;
2. a VEX-aware audit integrated into the Uyuni Java core and exposed through XML-RPC.

Both components communicate through Uyuni's PostgreSQL database.

### VEX ingestion

The ingestion component retrieves CSAF/VEX advisories from the SUSE public advisory repository.

For each document, the implementation:

1. retrieves the advisory and its published hash;
2. verifies the downloaded document;
3. parses the CSAF product tree and vulnerability information;
4. extracts supported VEX product-status relationships;
5. maps the vendor product information to Uyuni platforms and packages;
6. persists the resulting annotations in the Uyuni database.

Previously processed documents can be identified through their stored hashes so that unchanged advisories do not need to be processed again.

### Database extension

Uyuni-VEX introduces two additional database tables:

- `suseVEXHash`
- `suseVEXAnnotations`

`suseVEXHash` stores the hash associated with a processed advisory.

`suseVEXAnnotations` stores the VEX information associated with a CVE, platform, and package. Each annotation can include:

- CVE;
- platform;
- package name;
- VEX status;
- fix version, when available.

The implementation reuses the existing Uyuni CVE, platform, and package entities so that VEX annotations can be correlated with the information already used by the OVAL audit and system inventory.

## Supported VEX statuses

The current CSAF parser recognises the four VEX product-status values:

| CSAF/VEX status | Internal representation |
| --- | --- |
| `known_affected` | `AFFECTED` |
| `known_not_affected` | `NOT_AFFECTED` |
| `fixed` | `PATCHED` |
| `under_investigation` | `UNDER_INVESTIGATION` |

The audit then evaluates these annotations together with the packages installed on the managed system.

## VEX-aware audit

The VEX-aware audit is integrated into the Uyuni Java core.

It is exposed through the XML-RPC method:

```text
audit.listSystemsByPatchStatusVEX
```

The method receives an authenticated Uyuni session and a CVE identifier.

For each applicable managed system, the implementation evaluates the VEX annotations associated with the system platform and its installed packages.

The principal returned patch statuses are:

### `NOT_AFFECTED`

Returned when the applicable package is marked by the vendor as `known_not_affected`.

The current implementation can also produce this status when no annotated package applies to the installed package set.

### `PATCHED`

Returned when a fix version is available and the installed package version is equal to or newer than that version.

### `AFFECTED_PATCH_UNAVAILABLE`

Returned when the installed package remains affected and no applicable installed fix is available.

This includes, depending on the available information:

- `known_affected`;
- `under_investigation`;
- a `fixed` statement where the installed version is older than the fix version.

### CVEs without VEX annotations

The VEX-aware endpoint does not replace the existing OVAL audit.

If no VEX annotation exists for the requested CVE, the VEX-aware endpoint reports that the CVE is unavailable through this path. The traditional OVAL-based audit remains the appropriate mechanism for such cases.

## Requirements

Uyuni-VEX is intended to run as part of a Uyuni Server environment.

The implementation has been validated with:

- openSUSE Leap 15.6 managed systems;
- Python 3;
- Java;
- PostgreSQL;
- Uyuni Server;
- XML-RPC API access.

The Python component requires the dependencies used by the VEX processor, including PostgreSQL connectivity and HTTP access to retrieve CSAF/VEX advisories.

Database connection parameters are obtained from the Uyuni server configuration. Credentials must not be stored directly in source code or written to application logs.

## CSAF/VEX source

The current implementation consumes the CSAF/VEX documents published by SUSE:

```text
https://ftp.suse.com/pub/projects/security/csaf-vex/
```

The ingestion pipeline validates downloaded documents using the hashes published by the vendor before processing them.

## Typical workflow

A normal Uyuni-VEX workflow consists of the following steps.

### 1. Retrieve and process VEX advisories

The administrator runs or schedules the VEX ingestion component.

The processor retrieves new or modified SUSE CSAF/VEX advisories, verifies them, parses the supported relationships, and persists the resulting annotations.

### 2. Maintain the managed-system inventory

Managed systems continue to report their installed packages through the normal Uyuni mechanisms.

No separate VEX-specific system inventory is required.

### 3. Request a VEX-aware audit

An authenticated client invokes:

```text
audit.listSystemsByPatchStatusVEX
```

for the CVE being evaluated.

### 4. Interpret the result

The result should be considered together with the existing OVAL-based vulnerability information.

A `NOT_AFFECTED` VEX result can suppress an alert that would otherwise be generated exclusively from a package-version match, while affected or unresolved states remain visible for remediation or investigation.

## Security considerations

VEX-aware suppression depends on the correctness of several sources of information:

- the vendor-provided CSAF/VEX document;
- the mapping between vendor products and Uyuni platforms;
- the package relationship extracted from the CSAF product tree;
- the current package inventory of the managed system;
- the freshness of the imported VEX data.

An incorrect mapping or stale vendor statement can therefore lead to an incorrect audit decision.

For this reason, Uyuni-VEX complements rather than replaces the existing vulnerability assessment workflow.

Database passwords and other credentials must never be embedded in source code, committed to the repository, or written to logs.

## Current limitations

The current implementation has several known limitations.

### Vendor scope

The ingestion pipeline currently targets SUSE CSAF/VEX documents.

Support for additional vendors or other VEX representations can be added in future versions.

### Decision provenance

The XML-RPC response exposes the resulting patch status but does not currently expose the complete provenance of the decision.

In particular, it does not distinguish every case where `NOT_AFFECTED` originates from an explicit `known_not_affected` statement from cases where no applicable annotated package is installed.

### VEX justification

Additional CSAF information explaining why a product is considered not affected is not currently persisted in the VEX annotation table or exposed through the XML-RPC response.

Persisting this justification is planned as an improvement to audit traceability.

### Web interface

The implementation currently exposes the VEX-aware audit through the backend and XML-RPC API. Dedicated presentation of VEX information in the Uyuni web interface is future work.

## Validation

The implementation has been evaluated using three complementary validation approaches.

### End-to-end decision validation

Nine controlled CSAF/VEX cases exercise the complete path from parsing and database persistence to the XML-RPC result.

The cases cover:

- `known_not_affected`;
- `known_affected`;
- `fixed`;
- `under_investigation`;
- missing VEX data;
- package and platform mismatches.

Seven cases were fully verified and two produced the expected status while the endpoint did not expose sufficient provenance to distinguish the underlying condition.

### Systematic validation

A systematic battery of 120 synthetic cases exercises combinations of:

- VEX status;
- installed and non-installed packages;
- platform matching;
- fix-version relationships;
- multiple statements;
- ambiguous remediation information.

All 120 observed statuses matched their expected result. Of these, 108 were fully verified and 12 were verified at status level because the XML-RPC response does not expose decision provenance.

### Evaluation with real CVEs

A separate controlled evaluation used:

- 120 real CVEs;
- official openSUSE Leap 15.6 OVAL data;
- genuine vulnerable RPM versions;
- original SUSE CSAF/VEX documents;
- 19 distinct vulnerable packages;
- a disposable openSUSE Leap 15.6 managed system.

The OVAL-based audit reported all 120 prepared cases as vulnerable.

The VEX-aware audit:

- suppressed 69 findings;
- retained 51 findings;
- produced no other status changes;
- produced no execution errors.

This corresponds to:

- 57.5% suppression relative to the OVAL baseline;
- 42.5% retention.

The experiment deliberately installed vulnerable package versions so that the selected OVAL conditions matched. The result therefore measures the behaviour of the two audit paths on the controlled sample and must not be interpreted as a general false-positive rate for production systems.

The complete validation material is available under:

```text
softwarex-validation/
```

The real-CVE experiment is documented under:

```text
softwarex-validation/real-120/
```

## Automated tests

The repository also contains automated tests for the principal software components, including:

- VEX format detection;
- CSAF/VEX processing;
- persistence;
- advisory retrieval;
- VEX audit decision logic;
- XML-RPC integration.

Python tests can be executed using the project's `pytest` environment.

The Java audit decision logic is covered by the corresponding JUnit tests in the Uyuni Java core.

## Repository structure

The main Uyuni-VEX-related components can be found in the following areas:

```text
python/spacewalk/server/vex/
java/core/
softwarex-validation/
```

The first contains the Python VEX processing and persistence implementation, the second contains the Java-side VEX-aware audit integration, and the third contains the reproducibility and validation material used to evaluate the software.

## Reproducibility

The validation material contains the inputs, expected results, observed results, scripts, raw API responses, database evidence, and supporting execution information required to inspect the experiments described in the accompanying SoftwareX article.

The real-CVE evaluation uses preserved public vulnerability data and genuine package versions so that the comparison can be independently inspected without relying on the historical synthetic experiment.

## License

Uyuni-VEX is distributed under the same GPL-2.0 licensing terms applicable to the corresponding Uyuni source code in this repository.

## Further information

Project repository:

```text
https://github.com/naibu3/uyuni-VEX
```

For details of the implementation, validation data, and current software version, see the repository history and the published releases.
