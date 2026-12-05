<!--
SPDX-FileCopyrightText: 2026 SUSE LLC

SPDX-License-Identifier: Apache-2.0
-->

# The Uyuni sandbox

A devcontainer to develop Uyuni in a sandbox, alone or with AI agents (Claude
Code and opencode, ready to use). It has the Uyuni build toolchain
(Java 17, Maven, Ant, Node 22, Python, the linters, the translation tools) and
the VS Code extensions, so you and the agents build, lint and run the tests in
it, behind a firewall, without privileges and without your keys or
credentials: agents work best when they can check their work like a
developer. Root sets up the firewall when the container starts; the agents
have no root, no sudo and no capabilities, and reach only the allowlisted
domains (see [What the sandbox protects](#what-the-sandbox-protects)). The
design started from [agent-platform](https://github.com/szachovy/agent-platform).

To choose between the sandbox, the [server](../server/README.md) and
[glaipnir](../glaipnir/README.md), and for the prerequisites, how to start each
one, the pros, the cons and what to do and not to do, see
[the overview](../README.md).

## How to use it

The prerequisites and how to start the sandbox are in
[the overview](../README.md#sandbox).

### Work with the agents

Run them in the terminal of the container, or use the Claude Code extension of
VS Code:

```bash
claude      # Amazon Bedrock; /status shows the provider
opencode    # Amazon Bedrock; /models lists the models
```

They read the `AGENTS.md` and the skills of the repository, and short notes on
this sandbox (`SANDBOX.md`): the test database, the read-only git, what to
hand over. They run without asking before each action (`bypassPermissions` in
Claude Code, everything allowed in opencode, except reading secrets): the
sandbox is the hardening that makes this reasonable. Keep the confirmations
on your host. Their settings are managed by root and they cannot
change them; their sessions and sign-ins are kept in volumes across rebuilds.

To let them analyze files, such as a supportconfig or logs, put the files in
`~/uyuni-inputs` on the host, or in the directory `UYUNI_INPUTS` names when
the container starts. The agents find them at once in `/inputs`, read-only,
and unpack copies in the container. Give only files you may send to the model
provider, without passwords or keys, and remove them when you are done: every
sandbox sees them. The firewall limits where an agent could send them.

Tips:

- Give them hints, constraints and the history you know: the bug, the commit
  that changed the behaviour, what you already tried.
- Keep a terminal open on the host, for git and for what the sandbox blocks.
- They can clone the documentation, `uyuni-project/uyuni-docs`, under `~/src`
  in the container, and read it there.
- Mind the cost: you pay per token, output more than input, and the model
  reads the whole session again with every request. Keep sessions short: at a
  milestone, export the session (`/export` in Claude Code) and go on in a new
  one from a handover note (decisions, changed files, next steps). Both agents
  use Sonnet by default: switch to Opus (`/model` in Claude Code) only for hard
  problems.
  Every MCP server sends its tool descriptions with every request, so the
  sandbox has none: add one only when a task needs it.

### Build and test

The commands of `AGENTS.md` and of the skills work as in any checkout:

```bash
mvn -f java package                                      # Java
mvn -f java/core test -DskipTests=false -Dtest=<Class>  # Java tests, database on the host
npm --prefix web run build                               # frontend
python/linting/lint.sh -l <files>                        # Python lint
python3 -m pytest python/test/unit/                      # Python unit tests
reuse lint                                               # licensing
```

The Java tests need the test database on the host. On the host,

```bash
make -C java -f Makefile.docker confighost podmanrun 'DOCKER_VOLUMES=-v "$(CURDIR)/..:/manager:ro"'
```

writes `java/buildconf/test/rhn.conf` for it and starts it; the firewall lets
only its port, 5432, through to the host. The database runs the scripts of the
checkout, so the checkout is read-only there: with the default, writable mount,
an agent could change a script and write to your `.git` and `.devcontainer`.
The database listens on all the interfaces of the host, with the test password:
on a network you do not trust, block port 5432 in the firewall of the host. To
let the agents query another database on the host, for example the one of a
server, add its port: `SANDBOX_HOST_PORTS=5432,<port>`
([Configuration](#configuration)).

### Commit on the host

Git is read-only in the sandbox ([What the sandbox
protects](#what-the-sandbox-protects)): the agents change the files and hand
over the commits (files and messages), the push command and the pull request
text. On the host:

1. Review the changes: `git status`, `git diff`.
2. Commit them, signed, with the commands they handed over.
3. Push and open the pull request.

### Work on other branches: worktrees

Create the worktrees on the host, under `.worktrees/` (ignored by git), and
open each one in a sandbox of its own to work in it:

```bash
git worktree add .worktrees/<name> -b <name> <start>
```

In the sandbox of the main checkout, `.worktrees/` is read-only: the `.git`
file and the `.devcontainer` of a worktree run on your host too, so an agent
there could change them. The sandbox of a worktree has its repository
read-only like any other. A worktree per task also keeps the agents away from
your main checkout. Port a change to a release branch the same way, with one
worktree per branch.

### Network

By default the agents reach only the domains of `allowlist` and their
subdomains: the registries, GitHub, the VS Code marketplace, SonarQube Cloud,
Weblate and Bedrock, and the AWS sign-in endpoints (SSO, STS) of the regions
your Bedrock profile names. Other names do not resolve. The variables of the
firewall apply when the container is created: set them in the environment of
the host (in VS Code, the environment VS Code starts from), then recreate the
container. `devcontainer up` reuses an existing container and its old
settings, so the commands here remove it first:

```bash
# more domains, separated by commas
SANDBOX_ALLOW_DOMAINS=docs.python.org devcontainer up --remove-existing-container --workspace-folder . --config .devcontainer/sandbox/devcontainer.json
# the whole internet, still without the host, the local networks and SSH on port 22
SANDBOX_ALLOW_INTERNET=true devcontainer up --remove-existing-container --workspace-folder . --config .devcontainer/sandbox/devcontainer.json
```

The first start prepares the Java dependencies, among them openSUSE packages
from the mirror download.opensuse.org picks for you, which the allowlist
cannot know: add the mirror the log names to `SANDBOX_ALLOW_DOMAINS`, or start
once with `SANDBOX_ALLOW_INTERNET=true`. The packages stay in the
`uyuni-sandbox-m2` volume, so later starts need no mirror.

### Update and clean up

- The agents are installed at build time: "Rebuild Without Cache" in VS Code,
  or `devcontainer up --build-no-cache --remove-existing-container ...`, takes
  the latest versions. Pin them with `SANDBOX_CLAUDE_CODE_VERSION`,
  `SANDBOX_OPENCODE_VERSION` and `SANDBOX_TRUFFLEHOG_VERSION`.
- The volumes keep the agent settings, sessions and sign-ins, the shell
  history, the Maven repository and the analyzers of SonarQube for IDE. To
  start from scratch, remove the container and the volumes:

  ```bash
  docker volume rm uyuni-sandbox-bashhistory uyuni-sandbox-claude-code-config \
      uyuni-sandbox-opencode-config uyuni-sandbox-opencode-data uyuni-sandbox-m2 \
      uyuni-sandbox-sonarlint
  ```

- `~/.cache/uyuni-sandbox` holds what `prepare-host.sh` links for the git
  mounts, one directory per workspace; it can be removed with the container.

### Troubleshooting

| Symptom | What to do |
| --- | --- |
| `FAIL: Secrets in /home/node` | the command in the line shows the files; remove the secret, or add a false positive to `trufflehog-exclude` on the host and rebuild |
| `FAIL: ...` from `access.sh`, with the container running | the sandbox is not safe, and `first-start.sh` did not run: stop the container, fix what the line says and rebuild; do not use the agents in it |
| The container stops at the start | `docker logs <container>` says "The firewall could not be set up" and why, often a wrong `SANDBOX_*` value; the container stops so that nothing runs without the firewall |
| `Could not resolve host` | the domain is not in the allowlist: add it to `SANDBOX_ALLOW_DOMAINS` and rebuild the container ([Network](#network)) |
| `FAIL: VS Code set up its git credential helper` | set `"dev.containers.gitCredentialHelperConfigLocation": "none"` and `"dev.containers.copyGitConfig": false` in your VS Code user settings, then rebuild the container |
| Maven: `Could not find artifact org.glassfish.web:jakarta.servlet.jsp.jstl:jar:3.0.2-SNAPSHOT` | `java/pom.xml` asks for a version a fresh Maven repository does not have; until the fix is merged, use `3.0.2` there |
| `INFO: Nothing listens at ...:5432` | start the test database on the host ([Build and test](#build-and-test)) |
| `FAIL: Host port blocked at ...` | the database answers on another address than `host.containers.internal`; check `getent hosts host.containers.internal` |
| no name resolves after the host changed network | restart the container: it keeps the DNS servers of the network it started on |
| Claude Code or opencode: expired token | run `bedrock login` on the host again ([Models](#models)) |
| SonarQube for IDE: `Not authorized` in its log, no rules of SonarQube Cloud | the token VS Code keeps for the `uyuni-project` connection is missing or expired; outside the sandbox the extension goes on with the rules it synchronized before, so it shows here first. Create a token on SonarQube Cloud (My Account, Security) and paste it in the connection: "Generate Token" cannot reach the extension in the container |
| `Read-only file system` from git | git is read-only in the sandbox: run the command on the host |
| `ERROR importing cache manifest from ghcr.io/...` during the build | harmless: the published image is not there yet, the build goes on without it |

## Models

| Agent | Provider | Sign-in |
| --- | --- | --- |
| Claude Code | Amazon Bedrock, AWS profile `bedrock` | the Bedrock credentials below |
| opencode | Amazon Bedrock, AWS profile `bedrock`; or another provider, or a local Ollama | the Bedrock credentials below, or `opencode auth login` |

Codex is not installed: it is not among the agents that comply with the SUSE
internal best practices.

### Bedrock credentials

The sandbox gets the AWS files of a directory of their own,
`~/.config/uyuni-sandbox/bedrock/.aws`, mounted read-only at
`/home/node/.aws`; never your `~/.aws`, which may hold sessions with more
rights than the personal Bedrock role. Set it up with
[SUSE/bedrock-toolkit](https://github.com/SUSE/bedrock-toolkit), with `HOME`
set to the directory, because the SSO token cache is always under
`$HOME/.aws`:

```bash
export BEDROCK_HOME=~/.config/uyuni-sandbox/bedrock
HOME=$BEDROCK_HOME bedrock configure sso       # once
HOME=$BEDROCK_HOME bedrock setup --id <id>     # once, with the id from your admin
HOME=$BEDROCK_HOME bedrock login               # whenever the session expires
```

An SSO session lasts 8 hours by default and cannot be renewed from the
sandbox. For longer runs, the bedrock-toolkit guide describes an IAM user
access key (`bedrock configure access-key`). The directory is excluded from
the secret scan on purpose: the agents can read these credentials, which let
them call Claude models on your budget. Claude's own web search does not work
on Bedrock.

The region and the models are build options ([Configuration](#configuration)).
The AWS sign-in endpoints of the regions in the profile are allowed in the
firewall when the container is created: recreate it after you change them.

### Weblate key

For the `uyuni-translations` skill, `wlc` (the Weblate client) is installed
and `l10n.opensuse.org` is allowed. The key is optional: without it the agent
hands over the `wlc` commands. To give it one, copy your `wlc` configuration
(see the skill) into the directory of its own, which is mounted read-only at
`/home/node/.weblate`, and recreate the container:

```bash
install -m 600 ~/.config/weblate ~/.config/uyuni-sandbox/weblate/weblate
```

The agents are told not to read the file, but their shell runs as `node`, like
`wlc`: a hijacked agent can copy the key, lock components and commit, push or
pull translations as you. Give the key only when you run that skill, remove
the file afterwards, and revoke the key in your Weblate profile: removing the
file does not take back a copy.

### Other providers for opencode

Without SUSE credentials, or without Bedrock, opencode can use another
provider; Claude Code needs Bedrock. Set the providers opencode may use and
its default model before the container is built, and the API domain of the
provider before it starts. Then sign in once in the container with
`opencode auth login`: the sign-in stays in the `uyuni-sandbox-opencode-data`
volume. For example, for OpenAI:

```bash
export SANDBOX_OPENCODE_PROVIDERS=openai        # separated by commas, "*" for any
export SANDBOX_OPENCODE_MODEL=openai/gpt-5.5    # the default model, provider/model
export SANDBOX_ALLOW_DOMAINS=api.openai.com     # the API of the provider
devcontainer up --remove-existing-container --workspace-folder . --config .devcontainer/sandbox/devcontainer.json
```

`opencode models` lists the models it can use. opencode refuses a provider
that is not allowed, and a domain outside the allowlist does not resolve.

### Local models with Ollama

With [Ollama](https://ollama.com) on your host, the models run on your machine
and cost nothing, but they are weaker than Claude. Declare the models you
pulled at build time, and let the sandbox reach the port of Ollama:

```bash
export SANDBOX_OLLAMA_MODELS=qwen3-coder        # separated by commas
export SANDBOX_HOST_PORTS=5432,11434            # the test database and Ollama
devcontainer up --remove-existing-container --workspace-folder . --config .devcontainer/sandbox/devcontainer.json
```

The first model becomes the default of opencode, unless
`SANDBOX_OPENCODE_MODEL` names another. Ollama listens on `127.0.0.1` by
default, which the container cannot reach: start it on the address of
`host.containers.internal` (`getent hosts host.containers.internal` in the
container shows it), for example `OLLAMA_HOST=172.17.0.1` with the default
network of docker.

## What the sandbox protects

An agent can be turned against you by prompt injection: instructions hidden in
a web page, an issue, a pull request, a dependency or a file it reads. The
sandbox limits what such an agent can reach and send out, and what it can
break outside the workspace.

- **Firewall** (`init-firewall.sh`), set up by root when the container
  starts (`sandbox-start`): by default only the allowlisted domains and their
  subdomains. dnsmasq answers only for them and adds their addresses to the
  set the firewall opens, so other names do not resolve, and every DNS query
  goes through it, whatever resolver it asks. In every mode the host (except
  the ports of `SANDBOX_HOST_PORTS`), the local and private networks (your
  LAN, the VPN, cloud metadata), SSH on port 22 and IPv6 are blocked. With
  `SANDBOX_ALLOW_INTERNET=true`, SSH on other ports, such as 443, and the public
  addresses of the host are not.
- **No way to root**: the agents run as `node`, without sudo.
  no-new-privileges keeps setuid programs from giving root, and the container
  keeps only the capabilities root needs at the start: NET_ADMIN and NET_RAW
  for the firewall, FOWNER to remove the SSH agent sockets of VS Code. The
  firewall, the agents, their managed settings and instructions belong to
  root. A process limit stops runaway processes, and no Docker or podman
  socket is mounted.
- **Files that run on the host**: the repository, `.devcontainer` and
  `.worktrees` are mounted read-only, also for a linked worktree
  (`prepare-host.sh`). Git on
  the host runs the hooks and the settings such as `core.fsmonitor` it finds
  in the repository, wherever `.git` sends it (a `commondir` file, or a new
  `.git`, would send it elsewhere), and the next rebuild runs `.devcontainer`;
  none of it shows in a diff. So the agents do not commit: you do, on the
  host.
- **No keys or credentials**: in the repositories cloned in the container,
  commits are not signed, the credential helpers editors forward are not used,
  and the GitHub SSH remotes are fetched over HTTPS. gpg is not installed, so
  VS Code does not forward the GPG agent; root removes the SSH agent sockets
  VS Code forwards every second; the terminals do not ask VS Code for git
  credentials.
- **Checks at start** (`access.sh`): the firewall, the network blocks and the
  allowlist, privileges and capabilities, sockets and the git credential
  helper of VS Code, the owner of the files the agents must not change, the
  read-only repository, `.devcontainer`, `.worktrees` and `/inputs`, and secrets in
  `/home/node` and in the environment.

### Limits

- The agents can read and change everything in the workspace, including the
  ignored files the host runs later: `web/node_modules`, `java/repository`,
  build output, `.vscode`. Review the changes, and do not run builds on the
  host from a checkout an agent worked on without care.
- They can also create git repositories in the workspace, whose settings git
  runs. Do not run git on the host in a repository you did not create, and
  open the sandbox directly in the container: VS Code runs git in the
  repositories it finds when it opens a folder locally.
- VS Code keeps channels to the host that the sandbox cannot close: its IPC
  sockets let processes in the container talk to VS Code on the host, and its
  git credential helper gives your credentials to whoever calls it. Turn the
  helper off in your VS Code user settings
  (`"dev.containers.gitCredentialHelperConfigLocation": "none"`,
  `"dev.containers.copyGitConfig": false`; `access.sh` fails until you do),
  and for untrusted work start the sandbox with the devcontainer CLI, without
  VS Code.
- VS Code forwards the SSH agent of your host, and has no setting to turn it
  off ([vscode-remote-release#11413](https://github.com/microsoft/vscode-remote-release/issues/11413)).
  Root removes the socket every second: a process that connects in that second
  keeps its connection, and can ask your agent to sign until it closes it. Stop
  your SSH agent, or start the sandbox with the devcontainer CLI, for untrusted
  work.
- Even with the allowlist, what the agents read can leave the sandbox: an
  injected prompt can carry credentials of its own for an allowlisted service
  such as GitHub, npm or PyPI, and store the data there. With
  `SANDBOX_ALLOW_INTERNET=true`, it can go anywhere. What the agents read goes
  to the model provider too, the files of `/inputs` included.
- GitHub Codespaces ignores the bind mounts that make `.git`, `.devcontainer`
  and `/inputs` read-only, so the sandbox does not start there: `access.sh`
  fails on purpose.
- A container shares the kernel of the host, so a kernel bug can let a
  process out; [glaipnir](../glaipnir/README.md) runs the agents in a microVM.

## Configuration

Set these in the environment of the host before the container is created
(Rebuild Container in VS Code), or before building, for the build options.

| Variable | Default | Effect |
| --- | --- | --- |
| `SANDBOX_ALLOW_INTERNET` | `false` | `true`: the whole internet instead of the allowlist, also SSH on ports other than 22 and the public addresses of the host |
| `SANDBOX_ALLOW_DOMAINS` | | more domains the sandbox can reach, separated by commas |
| `SANDBOX_HOST_PORTS` | `5432` | the ports of the host the sandbox can reach, separated by commas (SSH, port 22, stays blocked) |
| `SANDBOX_ALLOW_NETWORKS` | | private networks the sandbox can reach, as CIDRs separated by commas (SSH, port 22, stays blocked) |
| `SANDBOX_AWS_REGION` | `eu-central-1` | Bedrock region (build) |
| `SANDBOX_CLAUDE_MODEL` | `eu.anthropic.claude-sonnet-5-5` | main model of Claude Code and opencode (build) |
| `SANDBOX_CLAUDE_OPUS_MODEL` | `eu.anthropic.claude-opus-5-5` | Opus model of Claude Code (build) |
| `SANDBOX_CLAUDE_HAIKU_MODEL` | `eu.anthropic.claude-haiku-5-5` | Haiku model of Claude Code (build) |
| `SANDBOX_OPENCODE_PROVIDERS` | `amazon-bedrock` | the providers opencode may use, separated by commas, `*` for any (build) |
| `SANDBOX_OPENCODE_MODEL` | | the default model of opencode, as `provider/model` (build) |
| `SANDBOX_OLLAMA_MODELS` | | models of an Ollama on the host, separated by commas (build) |
| `UYUNI_INPUTS` | `~/uyuni-inputs` | the directory of the host mounted read-only at `/inputs` |
| `SANDBOX_CLAUDE_CODE_VERSION`, `SANDBOX_OPENCODE_VERSION`, `SANDBOX_TRUFFLEHOG_VERSION` | `latest` | versions of the agents and of trufflehog (build) |

## Files

| File | Purpose |
| --- | --- |
| `Containerfile` | stages `toolchain`, `sandbox` (this devcontainer) and `server` (`../server`) |
| `prepare-host.sh` | runs on the host before the start: the Bedrock, Weblate and inputs directories, the AWS sign-in endpoints for the firewall, the `.worktrees` directory, the read-only git mounts |
| `sandbox-start` | the command of the container, run as root: the firewall, dnsmasq, and the removal of the SSH agent sockets of VS Code |
| `init-firewall.sh` | the firewall and the dnsmasq configuration |
| `access.sh` | the checks at start |
| `allowlist` | the domains the agents reach by default |
| `settings/` | the managed settings of Claude Code and opencode, and `secret-paths`, the files they must not read |
| `sudoers` | replaces the openSUSE default, which lets every user run any command with the root password |
| `trufflehog-exclude` | the paths the secret scan skips |
| `SANDBOX.md` | the rules of the sandbox, in the instructions of the agents |
| `first-start.sh`, `initialize.sh` | prepare the Maven and npm dependencies once per container |
| [`../glaipnir/`](../glaipnir/README.md) | glaipnir, to run the agents in a microVM |
