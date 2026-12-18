<!--
SPDX-FileCopyrightText: 2026 SUSE LLC

SPDX-License-Identifier: Apache-2.0
-->

## The Uyuni sandbox

You run in the sandbox devcontainer of the Uyuni repository. The
`AGENTS.md` and the skills of the repository apply; these rules come on top.
They describe this environment: they win over an `AGENTS_CUSTOM.md` written
for another one.

- A firewall limits what you can reach. By default only the allowlisted
  domains resolve (registries, GitHub:
  `/usr/local/share/sandbox/allowlist`; the model provider is yours to add);
  the host, the local networks, SSH on port 22 and IPv6 are blocked, except
  the Java test database on
  `host.containers.internal:5432` and the ports the user added. For Java
  tests, follow the `run-java-tests` skill: the user starts the database on
  the host. When you need another domain, ask the user to add it to
  `SANDBOX_ALLOW_DOMAINS`.
- The files the user gives you, such as a supportconfig or logs, are in
  `/inputs`, read-only. Unpack or copy them under `~/work`, never into the
  repository, and do not copy secrets or personal data from them into files,
  commits or messages.
- Do not create git repositories in the workspace: clone other repositories
  under `~/src`, for example the documentation,
  `https://github.com/uyuni-project/uyuni-docs` (shallow).
- Do not try to change the firewall or to get credentials. When something is
  blocked, say what and why you need it.
- Every request sends the whole session again: when it gets long, or at a
  milestone, offer to write a handover note (decisions, changed files, next
  steps) to go on in a new session.
