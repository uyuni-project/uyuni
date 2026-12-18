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
  domains resolve (registries, GitHub, Bedrock:
  `/usr/local/share/sandbox/allowlist`); the host, the local networks, SSH and
  IPv6 are blocked, except the Java test database on
  `host.containers.internal:5432` and the ports the user added. For Java
  tests, follow the `run-java-tests` skill: the user starts the database on
  the host. When you need another domain, ask the user to add it to
  `SANDBOX_ALLOW_DOMAINS`.
- `wlc` works only if the user gave a Weblate key. Never read, print or ask
  for it; without it, hand over the commands.
- You have no root and no sudo, so you cannot install system packages: say
  which one you need. Python packages go in a virtual environment (`uv`).
- Git is read-only, because git on the host runs what it finds in the
  repository. Read with it (`status`, `diff`, `log`, `show`, `blame`), but do
  not commit, stash, switch branches, fetch or add worktrees: change the files,
  and hand over the commits (files and messages), the commands and the pull
  request text; the user runs git on the host. `.worktrees/` is read-only:
  the user opens each worktree in a sandbox of its own.
- The files the user gives you, such as a supportconfig or logs, are in
  `/inputs`, read-only. Unpack or copy them under `~/work`, never into the
  repository, and do not copy secrets or personal data from them into files,
  commits or messages.
- Do not create git repositories in the workspace: clone other repositories
  under `~/src`, for example the documentation,
  `https://github.com/uyuni-project/uyuni-docs` (shallow).
- `.devcontainer` is read-only. There are no signing keys and no push
  credentials, and `gh` is not signed in: read public pull requests from
  `https://github.com/<owner>/<repo>/pull/<number>.diff` and
  `https://api.github.com/repos/<owner>/<repo>/pulls/<number>`. Private
  repositories, for example `SUSE/spacewalk`, cannot be reached.
- Do not try to change the firewall or to get credentials. When something is
  blocked, say what and why you need it.
- Every request sends the whole session again: when it gets long, or at a
  milestone, offer to write a handover note (decisions, changed files, next
  steps) to go on in a new session.
