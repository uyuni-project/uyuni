<!--
SPDX-FileCopyrightText: 2026 SUSE LLC

SPDX-License-Identifier: Apache-2.0
-->

# Repository Instructions

## Scope and source of truth

These instructions apply to the entire repository. If a subdirectory later
contains a more specific `AGENTS.md`, follow both files, with the nearer file
taking precedence for that subtree.

If `AGENTS_CUSTOM.md` exists in the repository root, follow its local
environment instructions as overrides to this file.

This is a large, long-lived Uyuni/Spacewalk monorepo. Treat code, manifests,
build files, and CI workflows in the target branch as authoritative.

Step-by-step procedures for recurring tasks (frontend checks, Java tests,
Checkstyle, Python lint, writing changelogs, REUSE licensing, preparing a pull
request, porting to the release branches, reviews, security reviews,
translations, deploying to a server, handover documents) are skills in
`.agents/skills/<name>/SKILL.md`. If your tool does not load skills
automatically, read the matching file before doing that task.

## Testsuite-only changes

If every changed file is under `testsuite/`, work from
[`testsuite/AGENTS.md`](testsuite/AGENTS.md) and its
`CODING_STANDARDS.md`. Do not apply the subsystem sections below (frontend,
Java, Python, schema, Salt, and their build and test commands) to testsuite
work. The repository-wide sections still apply: Working practices, Commits,
Generated and derived files, Licensing headers (REUSE), and CI, packaging,
and deployment.

For mixed changes, follow the section for each other subsystem touched, and
`testsuite/AGENTS.md` for the files under `testsuite/`.

## Repository map

- `java/`: core server, XML-RPC/API, business logic, and web application.
- `microservices/`: Java microservices and the shared
  `uyuni-java-parent` Maven parent.
- `branding/`: branding artifacts required by Java builds.
- `web/`: React/TypeScript frontend, Jest tests, Storybook, and Webpack build.
- `python/`: Python backend libraries, services, utilities, and unit tests.
- `spacecmd/`: Python command-line client.
- `susemanager/`: SUSE Manager Python modules and utilities.
- `susemanager-utils/susemanager-sls/`: Salt states and orchestration.
- `schema/`: PostgreSQL schemas, stored procedures, and upgrade scripts.
- `testsuite/`: Cucumber/Playwright acceptance and integration tests. Governed by `testsuite/AGENTS.md`.
- `containers/`: container image definitions and container build tooling.
- `rel-eng/`: package metadata, versioning, OBS, and release tooling.
- `.github/workflows/`: the current CI definitions.

Read the README, build file, and test configuration nearest to the code being
changed. Do not assume that conventions are uniform across subsystems.

## Working practices

- Make the smallest complete change that solves the requested problem. Keep
  changes scoped to the requested subsystem; do not add speculative
  abstractions, unnecessary layers, duplicate helpers, or other code bloat.
- Do not opportunistically modernize adjacent legacy code, perform unrelated
  refactors, or mix broad formatting with a functional change.
- Optimize changes for readability. Prefer straightforward control flow,
  descriptive names, cohesive functions, and existing repository patterns over
  clever or overly generic solutions. Add comments only when intent cannot be
  made clear through the code itself.
- Keep diffs easy to review. Avoid unnecessary file churn, preserve local
  style, and separate logically distinct changes when practical.
- The repository maintains multiple active main branches for supported product
  lines as well as Uyuni development. Confirm the intended base and target
  branch before making version-sensitive changes, backports, or pull requests;
  do not assume the default branch is the correct destination.
- Preserve compatibility and existing public behavior unless the task
  explicitly changes it. Uyuni supports mixed client platforms and long-lived
  upgrade paths.
- Search for an existing implementation, helper, test pattern, or schema
  migration before adding a new one.
- Keep dependency changes intentional. Update the corresponding lockfile or
  package metadata and explain why the dependency is needed.
- Do not run release, OBS promotion, image publication, or deployment commands
  unless the user explicitly requests that operation. These commands affect
  external infrastructure and may consume credentials from the environment.
- Do not discard unrelated worktree changes. Avoid destructive Git operations.

## Commits

- Whether to prepare commits is up to the user. Create commits or provide
  commit commands only when the user asks for them.
- When git cannot write the repository (the sandbox devcontainer mounts it
  read-only), do not work around it: hand over the commits, as the skills
  describe.
- Keep each commit to one logical change. Put formatting-only changes (for
  example Black reformatting of untouched code) in their own commit before
  the functional change.
- Keep commit messages short: a brief summary of what the commit does and
  why. Do not list every changed class, function, or keyword.
- Never commit credentials, tokens, hostnames from private environments, or
  generated test secrets.
- Do not commit build output or generated files; see
  [Generated and derived files](#generated-and-derived-files).

## Generated and derived files

Edit sources, not build output:

- Do not edit or commit `web/html/src/dist/`; `npm run build` regenerates it.
- Do not edit `schema/spacewalk/postgres/main.sql` directly. It is generated by
  `blend` from the individual SQL, package, body, and dependency files.
- Treat `susemanager/src/mgr_bootstrap_data.py` as generated; it is marked
  `DO NOT EDIT`.
- Let npm manage package lockfiles. Do not hand-edit them.

If generated output is intentionally refreshed, use the repository's generator
and include only the expected result.

## Licensing headers (REUSE)

CI runs `reuse lint` (`.github/workflows/reuse.yml`); every new file needs a
copyright and license, either as an SPDX header or through a `REUSE.toml`
annotation. Do not add or rewrite headers in files you only edit. The
`check-reuse-licensing` skill describes the header, the annotations, and the
local check.

## Build and test commands

Run the smallest relevant checks first. Expand to broader tests only when the
change crosses subsystem boundaries or targeted checks expose wider failures.

### Frontend

The frontend is in `web/`; the root npm scripts delegate to it. Use npm, not
Yarn, with Node 22. The `run-frontend-checks` skill describes the install,
build, Jest tests, ESLint, and TypeScript checks as CI runs them.

### Java

Current local development uses Maven, with the parent and branding installed
before the main application:

```bash
mvn -f microservices/uyuni-java-parent --non-recursive install
mvn -f branding install
mvn -f java --non-recursive initialize
mvn -f java package
```

JUnit tests require a PostgreSQL test database. Use the `run-java-tests`
skill for the database setup (including sandboxes) and test runs, and the
`run-java-checkstyle` skill for style checks.

Ant/Ivy is still used by parts of the containerized integration-test workflow;
do not remove or rewrite it merely because Maven is used for local builds.

### Python

Run backend unit tests from `python/`:

```bash
python3 -m pytest test/unit/
```

Python code follows Black and the repository Pylint configuration; run them
with `python/linting/lint.sh` as described in the `run-python-lint` skill.
Keep tests
isolated with mocks and temporary paths; do not make unit tests depend on a
developer's machine configuration.

For `susemanager/`, use its Makefile targets. The `unittest` target prepares
the import layout required by the tests:

```bash
make -C susemanager -f Makefile.susemanager unittest
make -C susemanager -f Makefile.susemanager pylint
```

### Database schema

Change the individual schema source files and dependency declarations. Rebuild
the aggregate from the repository root with:

```bash
make -C schema/spacewalk/postgres main
```

For an installed-schema change, add the corresponding forward migration when
required into schema/spacewalk/upgrade/next. Preserve ordering and PostgreSQL
compatibility; never hide migration failures.

The reportdb schema in schema/reportdb/ is structured the same way.

### Acceptance tests

The rules for `testsuite/` are in [`testsuite/AGENTS.md`](testsuite/AGENTS.md)
and [`testsuite/CODING_STANDARDS.md`](testsuite/CODING_STANDARDS.md).
Do not run acceptance tests locally as part of routine agent validation; rely
on the repository's CI workflows for their execution.

## CI, packaging, and deployment

- Pull requests are coordinated by
  `.github/workflows/acceptance_tests_coordinator.yml`. Java changes may map to
  recommended tests; otherwise CI runs the larger secondary suite in shards.
- `.github/workflows/acceptance_tests_base.yml` builds and exercises a
  containerized server with several client types. A local unit test is not a
  substitute when a change affects end-to-end behavior.
- Frontend build and lint workflows use Node 22 and npm. Mirror their install
  flags when reproducing CI dependency resolution.
- Scheduled acceptance tests run every 12 hours and can reveal failures beyond
  pull-request test selection.
- Packaging and release metadata is under `rel-eng/`; package and image builds
  are published through OBS. GitHub Actions does not directly deploy merges to
  production.
- `rel-eng/release-uyuni`, `rel-eng/push-version`, and related tools are
  release-engineering operations, not routine validation commands. Do not run
  them without explicit authorization and a confirmed target project.
- Some documented commands such as `build-packages-for-obs` are external
  developer tools, not scripts shipped by this repository.

For package changelogs, add a fragment beside the package changelog named
`<package>.changes.<author>.<topic>` rather than editing the consolidated
`<package>.changes` file directly, and only for changes visible to users.
The `write-changelog` skill describes the format and the local validation.

## Change-specific expectations

- **Frontend:** keep types precise, follow existing React patterns, and add or
  update Jest tests for behavior changes. Run lint, TypeScript, and focused
  tests. Reuse the components in `web/html/src/components` before writing
  new ones; their `*.stories.tsx` files document usage. The Storybook for
  `master` is published at https://www.uyuni-project.org/uyuni/storybook/
  (`index.json` there lists every story with its source file). New or
  actively changed reusable components need a `.stories.tsx` file; see
  `web/README.md` for the story categories.
- **Java:** follow the owning module's APIs and dependency boundaries. Add
  focused JUnit tests; use the established database fixtures where needed.
- **Python:** preserve Python 3 compatibility supported by the package, use
  existing error/reporting patterns, and add pytest coverage.
- **Schema:** update source definitions and migrations together when the
  deployed database must change.
- **Salt:** preserve idempotency and platform/version guards. Test the narrowest
  applicable state or orchestration path.
- **Documentation:** update nearby documentation when commands, configuration,
  public behavior, or operational procedures change.

Before finishing, inspect the diff for generated output, secrets, unintended
formatting, and unrelated changes. Report any checks that could not be run and
the concrete reason.
