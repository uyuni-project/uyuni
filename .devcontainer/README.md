<!--
SPDX-FileCopyrightText: 2026 SUSE LLC

SPDX-License-Identifier: Apache-2.0
-->

# Devcontainers for Uyuni

Two devcontainers with the same build toolchain (Java 17, Maven, Ant, Node 22,
Python, the linters and the translation tools), and one alternative with most
of it:

- [`sandbox`](sandbox/README.md): develop Uyuni in an isolated container,
  alone or with AI agents.
- [`server`](server/README.md): try your code on a running Uyuni server. For
  people only, not for AI agents.
- [`glaipnir`](glaipnir/README.md): run the AI agents in a microVM with
  glaipnir, from a terminal.

This page helps you choose. The README of each folder has the prerequisites,
how to start it and how to use it.

## Which one?

| You want to | Use |
| --- | --- |
| change the code, build it, run the unit tests and the linters | sandbox |
| give a task to an AI agent: fix a bug, review a pull request, port a change, resolve translation conflicts | sandbox |
| give an AI agent files to analyze, such as a supportconfig or logs | sandbox, or glaipnir |
| run the Java tests | sandbox (test database on your host) or server (its own) |
| see your change in the web UI, register a client, debug Tomcat or Taskomatic | server |
| run AI agents behind a kernel of their own, without VS Code | glaipnir |
| run the acceptance tests | none of them: they run in CI ([`testsuite/AGENTS.md`](../testsuite/AGENTS.md)) |

## At a glance

| | sandbox | server | glaipnir |
| --- | --- | --- | --- |
| For | developing, alone or with AI agents | trying your code on a running server | AI agents, from a terminal |
| AI agents | Claude Code, opencode 2 and Codex, with the provider and the model you choose | none | Claude Code and opencode 1, with the providers you set up on your host |
| Isolation | a container with a firewall, without privileges | none: privileged | a microVM, with a kernel of its own |
| Network | the allowlisted domains | unrestricted | the internet, without your VPN |
| What it can read of your accounts | a credentials directory of its own, and the sign-ins made in it | what VS Code gives to any devcontainer | your `~/.aws` if you ask for AWS, and a copy of your Claude Code and opencode data |
| Repository | your checkout, with `.git` read-only | your checkout | a clone that only the agents use |
| Files to analyze | read-only in `/inputs` | no | read-only in `/inputs` |
| Who commits | you, on the host | you | the agents, in the clone; you fetch |
| Editor | VS Code or a terminal | VS Code or a terminal | a terminal |
| Uyuni server | no | the stable release, with your code deployed | no |
| Java tests | test database on your host | its own test database | no database |
| System | openSUSE Leap 16 | openSUSE Leap 16 | openSUSE Tumbleweed |

## Shared by all

- The toolchain is the `toolchain` stage of
  [`sandbox/Containerfile`](sandbox/Containerfile).
- The "pre-built devcontainer" workflow publishes
  `ghcr.io/uyuni-project/uyuni/devcontainer-sandbox` and `devcontainer-server`.
  The sandbox is built on your machine with the first as a cache; the server
  runs the second.
- Both devcontainers get the VS Code extensions for the languages of the
  repository from [one Feature](editor/devcontainer-feature.json), not the ones
  for Docker and Kubernetes; the sandbox adds the extensions of the agents, the
  server Container Tools.
- GitHub Codespaces: the sandbox refuses to start there; the server is not
  tested.

## Coming from the old devcontainers

| Before | Now |
| --- | --- |
| `dev` | `server` |
| `dev-single` | `sandbox`: the same toolchain, on Leap 16 |
| `agent-platform` | `sandbox`: an isolation of its own, the agents with the provider you choose |
| `test` | removed: it could not be built any more |
