<!--
SPDX-FileCopyrightText: 2026 SUSE LLC

SPDX-License-Identifier: Apache-2.0
-->

# Devcontainers for Uyuni

Two devcontainers with the same build toolchain (Java 17, Maven, Ant, Node 22,
Python, the linters and the translation tools):

- [`sandbox`](sandbox/README.md): develop Uyuni in an isolated container,
  alone or with AI agents.
- [`server`](server/README.md): try your code on a running Uyuni server. For
  people only, not for AI agents.

This page helps you choose, and gives the essentials of each one: use cases,
features, prerequisites, how to run it, pros and cons, and what to do and not
to do. The README of each folder has the details.

## Which one?

| You want to | Use |
| --- | --- |
| change the code, build it, run the unit tests and the linters | sandbox |
| give a task to an AI agent: fix a bug, review a pull request, port a change, resolve translation conflicts | sandbox |
| give an AI agent files to analyze, such as a supportconfig or logs | sandbox |
| run the Java tests | sandbox (test database on your host) or server (its own, also in GitHub Codespaces) |
| see your change in the web UI, register a client, debug Tomcat or Taskomatic | server |
| run the acceptance tests | none of them: they run in CI ([`testsuite/AGENTS.md`](../testsuite/AGENTS.md)) |

## At a glance

| | sandbox | server |
| --- | --- | --- |
| For | developing, alone or with AI agents | trying your code on a running server |
| AI agents | Claude Code on Bedrock; opencode 2 on Bedrock, another provider or Ollama | none |
| Isolation | a container with a firewall, without privileges | none: privileged |
| Network | the allowlisted domains | unrestricted |
| What it can read of your accounts | a Bedrock directory of its own | what VS Code gives to any devcontainer |
| Repository | your checkout, with `.git` read-only | your checkout |
| Files to analyze | read-only in `/inputs` | no |
| Who commits | you, on the host | you |
| Editor | VS Code or a terminal | VS Code or a terminal |
| Uyuni server | no | the stable release, with your code deployed |
| Java tests | test database on your host | its own test database |
| System | openSUSE Leap 16 | openSUSE Leap 16 |

## sandbox

A container to develop Uyuni, with Claude Code and opencode ready to use. The
agents work without asking before each command, because the container limits
what they can reach: the allowlisted domains only, no privileges, no
credentials but the ones of the model provider, and the repository read-only.
Details:
[`sandbox/README.md`](sandbox/README.md).

### Use cases

- Develop and check any part of Uyuni: Java, the frontend, Python, the
  schema, Salt, the translations.
- Give a task to an AI agent: a bug from an issue, a review of a change, a
  port to a release branch.
- Run the unit tests, the linters, the REUSE check, and the Java tests against
  the test database on your host.
- Let an agent analyze files you give it, such as a supportconfig or logs.
- Work on several branches at once, with one git worktree per task.

### Features

- The Uyuni build toolchain on openSUSE Leap 16, with uv, ripgrep, fd and
  trufflehog, and the VS Code extensions for its languages.
- Claude Code and opencode 2 on Amazon Bedrock, with settings that root owns
  and the agents cannot change. Without SUSE credentials, opencode on another
  provider or on a local Ollama.
- The files you give the agents, read-only in `/inputs`.
- A firewall: only the allowlisted domains (registries, GitHub, the VS Code
  marketplace, SonarQube Cloud, Bedrock). Your host, LAN and VPN, SSH and IPv6
  are blocked, except the port of the test database.
- No root for the agents: no sudo, `no-new-privileges`, the fewest
  capabilities, a process limit.
- `.git` and `.devcontainer` read-only, so nothing the agents write runs on
  your host through git or a rebuild; `.worktrees` too. Linked worktrees
  work when opened on their own.
- No keys from your host: the SSH agent sockets of VS Code are removed, there
  is no GPG agent, and a check fails while the git credential helper of
  VS Code is set up.
- Checks at every start (`access.sh`), with a secret scan.
- Volumes keep the sessions of the agents, the shell history and the Maven
  repository across rebuilds.

### Prerequisites

- Linux, with docker 20.10 or later, or podman 4.7 or later (rootless works).
- VS Code with the Dev Containers extension, or the devcontainer CLI.
- A checkout of the repository: a clone or a linked worktree.
- About 10 GB of free disk, for the image and the dependencies.
- For the agents, access to Claude on Amazon Bedrock (at SUSE, through the
  internal AI page, following the AI assistant policy and its training), set
  up in `~/.config/uyuni-sandbox/bedrock`
  ([Bedrock credentials](sandbox/README.md#bedrock-credentials)). Without SUSE
  credentials, opencode with an account of another provider, or with Ollama
  on your host ([Other providers](sandbox/README.md#other-providers-for-opencode)).
- In your VS Code user settings,
  `"dev.containers.gitCredentialHelperConfigLocation": "none"` and
  `"dev.containers.copyGitConfig": false`: the checks fail without them.
  They apply to every devcontainer you open: VS Code no longer copies your git
  configuration into containers, nor gives them your git credentials.
- For the Java tests, the test database on your host, with the checkout
  read-only: the command is in the [sandbox README](sandbox/README.md#build-and-test).

### How to run

In VS Code: "Dev Containers: Open Folder in Container...", the checkout, then
"Uyuni Sandbox". Or with the CLI, from the checkout (add `--docker-path podman`
for podman):

```bash
devcontainer up --workspace-folder . --config .devcontainer/sandbox/devcontainer.json
devcontainer exec --workspace-folder . --config .devcontainer/sandbox/devcontainer.json bash
```

Then start `claude` or `opencode` in the terminal of the container, and put
the files you want them to analyze in `~/uyuni-inputs`. At every start,
`access.sh` prints its checks, one `PASS` or `FAIL` line each, and the start
stops at the first failure. The first start also prepares the Maven and npm
dependencies, which takes a few minutes: it needs the openSUSE mirror named in
its log in `SANDBOX_ALLOW_DOMAINS`, or one start with
`SANDBOX_ALLOW_INTERNET=true` ([Network](sandbox/README.md#network)). With the
CLI, add `--remove-existing-container` to `devcontainer up` after you change a
`SANDBOX_*` variable: it reuses an existing container otherwise.

### Pros

- The agents can work without a confirmation for each command: the container
  limits what they reach and send, whatever they are told to do.
- Your credentials, your keys and your networks stay out of their reach.
- Nothing the agents write in `.git` or `.devcontainer` runs on your host.
- The toolchain, the tests and the test database are ready.

### Cons

- Git is read-only: the agents hand over the commits, and you run them on the
  host.
- VS Code keeps channels to the host that a container cannot close (its IPC
  sockets): for untrusted work, use the devcontainer CLI without VS Code.
- A container shares the kernel of your host.
- A domain outside the allowlist needs `SANDBOX_ALLOW_DOMAINS` and a rebuild.
- No Uyuni server, and nothing that needs your credentials or the SUSE
  network.
- Without Bedrock, only opencode: Claude Code needs Bedrock.
- Not for GitHub Codespaces, which ignores the bind mounts its protections
  need: the sandbox refuses to start there.
- A Bedrock session expires (after 8 hours by default) and is renewed on the
  host, and every token costs money.

### Do

- Open the checkout directly in the container, and keep a terminal on the
  host for git.
- Review `git diff` before you commit what the agents handed over.
- Use one worktree per task, under `.worktrees/`, and open each one in a
  sandbox of its own.
- Keep the sessions short, on Sonnet: at a milestone, go on in a new session
  from a handover note.
- Add the domains you need with `SANDBOX_ALLOW_DOMAINS`, rather than opening
  the whole internet.
- Keep files in `~/uyuni-inputs` only while you need them: every sandbox sees
  them.

### Don't

- Don't open the checkout locally in VS Code first: VS Code runs git in the
  repositories it finds, also in those an agent created.
- Don't run git on the host in a repository an agent created, and don't run
  builds on the host with files the agents changed (`web/node_modules`,
  `.vscode`) before you review them.
- Don't put credentials in the workspace or in the environment: the agents
  could read them, and the secret scan fails.
- Don't give the agents files you may not send to the model provider, or
  files with passwords or keys.
- Don't mount your `~/.aws`, and don't work around the read-only git.
- Don't set `SANDBOX_ALLOW_INTERNET=true` for untrusted work.

## server

A privileged devcontainer with systemd and podman. At its first start it
installs the latest stable Uyuni server and deploys the code of your checkout
on it; in GitHub Codespaces, it skips the server and runs the Java tests. For
people only. Details: [`server/README.md`](server/README.md).

### Use cases

- Try a change on a running server: in the web UI, through the API, in
  Taskomatic.
- Debug Tomcat, Taskomatic or the search server from VS Code.
- Run the Java tests against its own test database, also in GitHub
  Codespaces.
- Register a test client (the Salt ports are published).
- Reproduce a bug of the stable release.

### Features

- The toolchain and the VS Code extensions of the sandbox.
- The latest stable Uyuni server, installed with `mgradm` at the first start,
  with your checkout deployed on it (`UYUNI_SERVER_DEPLOY=false` keeps the
  stable release). Its images stay in a volume, so a rebuild installs it again
  without downloading them.
- `deploy.sh --mode container` deploys Java, the frontend and the Salt states;
  the `deploy-to-server` skill gives the commands for the other parts.
- The Java test database, in a second container, and the configuration of the
  tests, written at the first start.
- `UYUNI_SERVER_INSTALL=false` skips the server. It is the default in GitHub
  Codespaces, where the machine has at least 4 cores and 16 GB of RAM.
- Debug ports for Tomcat, Taskomatic and the search server, and `mgrctl`
  without sudo.
- An image published by CI, `ghcr.io/uyuni-project/uyuni/devcontainer-server`.

### Prerequisites

- Linux, with docker and Docker Compose, or podman with `podman-compose` or
  its Docker compatibility socket. The container runs privileged.
- VS Code with the Dev Containers extension, or the devcontainer CLI.
- What a Uyuni server needs: at least 4 CPU cores and 16 GB of RAM for a test
  installation ([hardware requirements](https://www.uyuni-project.org/uyuni-docs/en/uyuni/installation-and-upgrade/hardware-requirements.html)),
  and disk for the images and the data of the server, much more if you
  synchronize repositories.
- The ports 443, 80, 4505 and 4506 free on your host.
- Or GitHub Codespaces: a machine with 4 cores for the tests, with 8 cores and
  32 GB of RAM for the server.

### How to run

In VS Code: "Dev Containers: Reopen in Container", then "Uyuni Dev Server (no
agents)". Or with the CLI, from the checkout:

```bash
devcontainer up --workspace-folder . --config .devcontainer/server/devcontainer.json
devcontainer exec --workspace-folder . --config .devcontainer/server/devcontainer.json bash
```

The first start installs the server and deploys your checkout, in several
minutes (`~/.cache/uyuni-server-setup.log`). Then open <https://localhost>
(user `admin`, password `admin`). To deploy new changes:

```bash
java/scripts/maven/deploy.sh all --mode container -R -r
```

In GitHub Codespaces, create a codespace with the configuration "Uyuni Dev
Server (no agents)" ([how](server/README.md#github-codespaces)): it starts
without the server, and `uyuni-server-setup server` installs it.

### Pros

- A running server with your code, without preparing a machine.
- Short cycles for Java, the frontend and Salt: build, deploy, restart.
- A debugger on the Java services.
- A rebuild gives a fresh server quickly, from the images it keeps.

### Cons

- No isolation: the container is privileged, and VS Code gives it what it
  gives to any devcontainer.
- Heavy: a Uyuni server needs a lot of RAM and disk.
- It runs the stable release, and a deploy does not migrate the database:
  your schema changes do not apply.
- `deploy.sh` does not cover every part: the others are copied by hand, with
  the commands of the `deploy-to-server` skill.
- The ports 443, 80, 4505 and 4506 of your host must be free.
- Not tested in GitHub Codespaces. There, the test database is not forwarded,
  and the server needs a machine with 8 cores.

### Do

- Deploy with `deploy.sh`, and with the `deploy-to-server` skill for the rest.
- Read the banner of the terminal and the setup log after the first start; run
  `uyuni-server-setup server` again after a failure.
- In Codespaces, stop the codespace when you are done.

### Don't

- Don't run AI agents here: the container is privileged and has none of the
  protections of the sandbox.
- Don't expose it: `admin`/`admin` and the debug ports are for development.
- Don't expect your schema changes on it.

## Shared by all

- The toolchain is the `toolchain` stage of
  [`sandbox/Containerfile`](sandbox/Containerfile).
- The "pre-built devcontainer" workflow publishes
  `ghcr.io/uyuni-project/uyuni/devcontainer-sandbox` and `devcontainer-server`.
  The sandbox is built on your machine with the first as a cache; the server
  runs the second.
- Both devcontainers install the VS Code extensions for the languages of the
  repository, not the ones for Docker and Kubernetes; the sandbox adds Claude
  Code and opencode, the server Container Tools.
- The files you give the agents go in `~/uyuni-inputs` (`UYUNI_INPUTS` names
  another directory): the sandbox mounts it read-only at `/inputs`.
- GitHub Codespaces: the sandbox refuses to start there; the server starts
  there without its server (not tested).

## Coming from the old devcontainers

| Before | Now |
| --- | --- |
| `dev` | `server` |
| `dev-single` | `sandbox`: the same toolchain, on Leap 16 |
| `agent-platform` | `sandbox`: an isolation of its own, the agents on Bedrock |
| `test` | removed: it could not be built any more |
