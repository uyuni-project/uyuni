<!--
SPDX-FileCopyrightText: 2026 SUSE LLC

SPDX-License-Identifier: Apache-2.0
-->

## The Uyuni sandbox

You run in the sandbox devcontainer of the Uyuni repository. The
`AGENTS.md` and the skills of the repository apply; these rules come on top.
They describe this environment: they win over an `AGENTS_CUSTOM.md` written
for another one.

- The files the user gives you, such as a supportconfig or logs, are in
  `/inputs`, read-only. Unpack or copy them under `~/work`, never into the
  repository, and do not copy secrets or personal data from them into files,
  commits or messages.
- Do not create git repositories in the workspace: clone other repositories
  under `~/src`, for example the documentation,
  `https://github.com/uyuni-project/uyuni-docs` (shallow).
- Every request sends the whole session again: when it gets long, or at a
  milestone, offer to write a handover note (decisions, changed files, next
  steps) to go on in a new session.
