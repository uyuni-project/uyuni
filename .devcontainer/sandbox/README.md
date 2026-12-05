<!--
SPDX-FileCopyrightText: 2026 SUSE LLC

SPDX-License-Identifier: Apache-2.0
-->

# The Uyuni sandbox

A devcontainer to develop Uyuni in a sandbox, alone or with AI agents (Claude
Code, opencode and Codex, with the provider and the model you choose). It has
the Uyuni build toolchain (Java 17, Maven, Ant, Node 22, Python, the linters,
the translation tools) and the VS Code extensions, so you and the agents build,
lint and run the tests in it, behind a firewall, without privileges and without
your keys or credentials: agents work best when they can check their work like
a developer. Root sets up the firewall when the container starts; the agents
have no root, no sudo and no capabilities, and reach only the allowlisted
domains (see [What the sandbox protects](#what-the-sandbox-protects)). The
design started from [agent-platform](https://github.com/szachovy/agent-platform).

To choose between the sandbox, the [server](../server/README.md) and
[glaipnir](../glaipnir/README.md), see [the overview](../README.md).

## Prerequisites

- Linux, with docker 20.10 or later, or podman 4.7 or later (rootless works).
- VS Code with the Dev Containers extension, or the devcontainer CLI.
- A checkout of the repository: a clone or a linked worktree.
- About 10 GB of free disk, for the image and the dependencies.
- For the agents, access to a model: an account of a provider, Amazon
  Bedrock, Google Vertex AI, an AI gateway, or Ollama on your host
  ([AI providers](#ai-providers)). At SUSE, follow the AI assistant policy and
  its training.
- In your VS Code user settings,
  `"dev.containers.gitCredentialHelperConfigLocation": "none"` and
  `"dev.containers.copyGitConfig": false`: the checks fail without them.
  They apply to every devcontainer you open: VS Code no longer copies your git
  configuration into containers, nor gives them your git credentials.
- For the Java tests, the test database on your host
  ([Build and test](#build-and-test)).

## Start it

In VS Code: "Dev Containers: Open Folder in Container...", the checkout, then
"Uyuni Sandbox". Or with the CLI, from the checkout (on a podman-only machine
add `--docker-path podman`):

```bash
devcontainer up --workspace-folder . --config .devcontainer/sandbox/devcontainer.json
devcontainer exec --workspace-folder . --config .devcontainer/sandbox/devcontainer.json bash
```

At every start, `access.sh` prints its checks, one `PASS` or `FAIL` line each,
and the start stops at the first failure. The first start also prepares the
Maven and npm dependencies, in a few minutes, from an openSUSE mirror that the
allowlist cannot know ([Network](#network)).

## How to use it

### Work with the agents

Choose the provider and the model first ([AI providers](#ai-providers)). Then
run the agents in the terminal of the container, or use their extensions of
VS Code:

```bash
claude      # /status shows the provider
opencode    # /models lists the models
codex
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
  one from a handover note (decisions, changed files, next steps). Use a
  cheaper model by default, and a stronger one (`/model` in Claude Code) only
  for hard problems.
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

Create the worktrees on the host, anywhere outside the checkout, and open
each one in a sandbox of its own to work in it:

```bash
git worktree add ../<name> -b <name> <start>
```

The sandbox does not start when a worktree is inside the checkout: the `.git`
file and the `.devcontainer` of a worktree run on your host too, so an agent
could change them. The sandbox of a worktree has its repository read-only
like any other. In the container, `git worktree list` shows the worktrees as
prunable, because their paths are on the host; the repository is read-only, so
nothing is pruned. A worktree per task also keeps the agents
away from your main checkout. Port a change to a release branch the same way,
with one worktree per branch.

### Network

By default the agents reach only the domains of `allowlist` and their
subdomains: the registries, GitHub, the VS Code marketplace and SonarQube
Cloud. The AI provider is not among them: add its domains with
`SANDBOX_ALLOW_DOMAINS` ([AI providers](#ai-providers)). Other names do not
resolve. Add the domains you need rather than the whole internet, which is not
for untrusted work.
The variables of the firewall apply when the container is created: set them
in the environment of the host (in VS Code, the environment VS Code starts
from), then recreate the container. `devcontainer up` reuses an existing
container and its old settings, so the commands here remove it first:

```bash
# more domains, separated by commas
SANDBOX_ALLOW_DOMAINS=docs.python.org devcontainer up --remove-existing-container --workspace-folder . --config .devcontainer/sandbox/devcontainer.json
# the whole internet, still without the local networks and SSH on port 22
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
  `SANDBOX_OPENCODE_VERSION`, `SANDBOX_CODEX_VERSION` and
  `SANDBOX_TRUFFLEHOG_VERSION`.
- The volumes keep the agent settings, sessions and sign-ins, the shell
  history, the Maven repository and the analyzers of SonarQube for IDE. To
  start from scratch, remove the container and the volumes:

  ```bash
  docker volume rm uyuni-sandbox-bashhistory uyuni-sandbox-claude-code-config \
      uyuni-sandbox-codex-config uyuni-sandbox-opencode-config \
      uyuni-sandbox-opencode-data uyuni-sandbox-m2 uyuni-sandbox-sonarlint
  ```

- `~/.cache/uyuni-sandbox` holds what `prepare-host.sh` links for the git
  mounts, one directory per workspace; it can be removed with the container.

### Troubleshooting

| Symptom | What to do |
| --- | --- |
| `FAIL: Secrets in /home/dev` | the command in the line shows the files; remove the secret, or add a false positive to `trufflehog-exclude` on the host and rebuild |
| `FAIL: ...` from `access.sh`, with the container running | the sandbox is not safe, and `first-start.sh` did not run: stop the container, fix what the line says and rebuild; do not use the agents in it |
| The container stops at the start | `docker logs <container>` says "The firewall could not be set up" and why, often a wrong `SANDBOX_*` value; the container stops so that nothing runs without the firewall |
| `Could not resolve host` | the domain is not in the allowlist: add it to `SANDBOX_ALLOW_DOMAINS` and rebuild the container ([Network](#network)) |
| `FAIL: VS Code set up its git credential helper` | set `"dev.containers.gitCredentialHelperConfigLocation": "none"` and `"dev.containers.copyGitConfig": false` in your VS Code user settings, then rebuild the container |
| `INFO: Nothing listens at ...:5432` | start the test database on the host ([Build and test](#build-and-test)) |
| `FAIL: Host port blocked at ...` | the database answers on another address than `host.containers.internal`; check `getent hosts host.containers.internal` |
| no name resolves after the host changed network | restart the container: it keeps the DNS servers of the network it started on |
| An agent is signed out, or its token expired | sign in again in the container: `/login` in Claude Code, `codex login`, `opencode auth login`; with Bedrock SSO or Vertex, sign in again on the host ([AI providers](#ai-providers)) |
| SonarQube for IDE: `Not authorized` in its log, no rules of SonarQube Cloud | the token VS Code keeps for the `uyuni-project` connection is missing or expired; outside the sandbox the extension goes on with the rules it synchronized before, so it shows here first. Create a token on SonarQube Cloud (My Account, Security) and paste it in the connection: "Generate Token" cannot reach the extension in the container |
| `Read-only file system` from git | git is read-only in the sandbox: run the command on the host |
| `ERROR importing cache manifest from ghcr.io/...` during the build | harmless: the published image is not there yet, the build goes on without it |

## AI providers

The agents come without a provider or a model: the sandbox does not choose
them for you. Use the agents and the providers your organization allows.
Choose them in the container, once; the choice stays in the volumes of the
agents across rebuilds. It takes two steps:

1. Allow the domains of the provider: add them to `SANDBOX_ALLOW_DOMAINS`
   ([Network](#network)) and recreate the container.
2. Sign in, or write the provider and the model in the configuration of the
   agent, in the container, as its documentation says:
   `~/.claude/settings.json` for Claude Code, `~/.opencode/opencode.json` for
   opencode and `~/.codex/config.toml` for Codex. The sections below say what
   the sandbox changes.

| Provider | Domains | Sign-in or configuration |
| --- | --- | --- |
| Anthropic account, for Claude Code | `api.anthropic.com,platform.claude.com,claude.ai` | `/login` in `claude` |
| ChatGPT or OpenAI API, for Codex | `api.openai.com,auth.openai.com,chatgpt.com` | `codex login --device-auth`, or `codex login --with-api-key`, which reads the key on its standard input |
| Any provider of opencode | the API of the provider | `opencode auth login`; `opencode models` lists the models |
| Amazon Bedrock | `bedrock-runtime.<region>.amazonaws.com,portal.sso.<region>.amazonaws.com,oidc.<region>.amazonaws.com,sts.<region>.amazonaws.com,sts.amazonaws.com` | [below](#amazon-bedrock) |
| Google Vertex AI | `aiplatform.googleapis.com,oauth2.googleapis.com` | [below](#google-vertex-ai) |
| An AI gateway | its host | [below](#an-ai-gateway) |
| Ollama on your host | none, but `SANDBOX_HOST_PORTS` | [below](#local-models-with-ollama) |

For the browser sign-ins, open the URL the agent shows in a browser on the
host, and give the agent the code the page shows. The settings of root
(`/etc/claude-code`, `/etc/opencode`, `/etc/codex`) only restrict the agents:
no web search, no reading of the `secret-paths`, no updates. Codex has no
rules for `secret-paths`, and its own sandbox, which the container cannot
give, is off.

### Credentials in a file

What a provider needs in a file goes in `~/.config/uyuni-sandbox/credentials`
on the host, a directory of its own: the sandbox mounts it read-only at
`/home/dev/.credentials`, and `~/.aws` and `~/.config/gcloud` point to its
`.aws` and `gcloud`. Never mount your own `~/.aws`, which may hold sessions
with more rights, and do not put credentials in the workspace or in the
environment: the agents could read them, and the secret scan fails. The agents
can read the credentials directory, which is excluded from the secret scan on
purpose: they can use what is in it, on your budget. Leave it empty when you
sign in in the container.

### Amazon Bedrock

Set up the AWS profile on the host once, with the credentials directory as
`HOME`, because the AWS CLI keeps the SSO token under `$HOME/.aws`. Sign in
again when the session expires: the sandbox cannot renew it.

```bash
HOME=~/.config/uyuni-sandbox/credentials aws configure sso --profile <profile>
HOME=~/.config/uyuni-sandbox/credentials aws sso login --profile <profile>
```

Then give the agents the profile, the region and the model:
[Claude Code](https://code.claude.com/docs/en/amazon-bedrock) with
`CLAUDE_CODE_USE_BEDROCK`, `AWS_PROFILE`, `AWS_REGION` and `ANTHROPIC_MODEL` in
the `env` of its settings,
[opencode](https://opencode.ai/docs/providers/#bedrock) with its
`amazon-bedrock` provider.

### Google Vertex AI

Sign in on the host, in a directory of its own, so that the sandbox does not
see your other Google sessions; the container sees it as `~/.config/gcloud`:

```bash
CLOUDSDK_CONFIG=~/.config/uyuni-sandbox/credentials/gcloud gcloud auth application-default login --project <project>
```

A regional location needs `<location>-aiplatform.googleapis.com` instead of
`aiplatform.googleapis.com`. Then give the agents the project, the location and
the model: [Claude Code](https://code.claude.com/docs/en/google-vertex-ai) with
`CLAUDE_CODE_USE_VERTEX`, `CLOUD_ML_REGION`, `ANTHROPIC_VERTEX_PROJECT_ID` and
`ANTHROPIC_MODEL` in the `env` of its settings,
[opencode](https://opencode.ai/docs/providers/#vertex) with its `google-vertex`
provider, where the ids of the Claude models end in `@default`
(`opencode models` lists them).

### An AI gateway

Add the host of the gateway to `SANDBOX_ALLOW_DOMAINS`, and put its token in a
file of the credentials directory. Most gateways speak the OpenAI API:
[opencode](https://opencode.ai/docs/providers/#gateway-model-discovery) lists
their models with `discovery` and reads the token with
`"apiKey": "{file:~/.credentials/<file>}"`, and Codex takes a
[custom provider](https://developers.openai.com/codex/config-advanced). Claude
Code needs a gateway that speaks the Anthropic API
([LLM gateways](https://code.claude.com/docs/en/llm-gateway)), and reads the
token with `"apiKeyHelper": "cat ~/.credentials/<file>"`. A gateway on a
private network also needs:

- its address in `SANDBOX_ALLOW_NETWORKS`;
- a name the container resolves (`getent hosts <gateway>`): docker does not
  always use the DNS of a VPN;
- if a company CA signs its certificate, the CA file in the credentials
  directory, and the agent started with
  `NODE_EXTRA_CA_CERTS=~/.credentials/<ca>.crt`.

### Local models with Ollama

With [Ollama](https://ollama.com) on your host, the models run on your machine
and cost nothing, but they are weaker. Let the sandbox reach its port with
`SANDBOX_HOST_PORTS=5432,11434` (the test database and Ollama). In opencode,
set `http://host.containers.internal:11434/v1` as the `baseURL` of the
[`ollama` provider](https://opencode.ai/docs/providers/#ollama), which then
lists the models you pulled. Ollama listens on `127.0.0.1` by default, which
the container cannot reach: start it on the address of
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
- **No way to root**: the agents run as `dev`, without sudo.
  no-new-privileges keeps setuid programs from giving root, and the container
  keeps only the capabilities root needs at the start: NET_ADMIN and NET_RAW
  for the firewall, FOWNER to remove the SSH agent sockets of VS Code. The
  firewall, the agents, their managed settings and instructions belong to
  root. A process limit stops runaway processes, and no Docker or podman
  socket is mounted.
- **Files that run on the host**: the repository and `.devcontainer` are
  mounted read-only, also for a linked worktree, and no worktree may be inside
  the checkout (`prepare-host.sh`). Git on the host runs the hooks and the
  settings such as `core.fsmonitor` it finds in the repository, wherever
  `.git` sends it (a `commondir` file, or a new `.git`, would send it
  elsewhere), and the next rebuild runs `.devcontainer`; none of it shows in a
  diff. So the agents do not commit: you do, on the host.
- **No keys or credentials**: in the repositories cloned in the container,
  commits are not signed, the credential helpers editors forward are not used,
  and the GitHub SSH remotes are fetched over HTTPS. gpg is not installed, so
  VS Code does not forward the GPG agent; root removes the SSH agent sockets
  VS Code forwards every second; the terminals do not ask VS Code for git
  credentials.
- **Checks at start** (`access.sh`): the firewall, the network blocks and the
  allowlist, privileges and capabilities, sockets and the git credential
  helper of VS Code, the owner of the files the agents must not change, the
  read-only repository, `.devcontainer` and `/inputs`, and secrets in
  `/home/dev` and in the environment.

### Limits

- The `secret-paths` rules stop only the file tools of Claude Code and
  opencode: a shell command such as `cat` reads the same files, and Codex has
  no rules. They are a safety net against mistakes, not a protection. What
  protects you is that the container holds no secrets but the ones you hand
  over, which `access.sh` checks at every start. The agents can read those: the
  credentials directory and their own sign-ins.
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
| `UYUNI_INPUTS` | `~/uyuni-inputs` | the directory of the host mounted read-only at `/inputs` |
| `SANDBOX_CLAUDE_CODE_VERSION`, `SANDBOX_OPENCODE_VERSION`, `SANDBOX_CODEX_VERSION`, `SANDBOX_TRUFFLEHOG_VERSION` | `latest` | versions of the agents and of trufflehog (build) |

## Files

| File | Purpose |
| --- | --- |
| `Containerfile` | stages `toolchain`, `sandbox` (this devcontainer) and `server` (`../server`) |
| `prepare-host.sh` | runs on the host before the start: the credentials and inputs directories, the read-only git mounts, the check that no worktree is inside the checkout |
| `sandbox-start` | the command of the container, run as root: the firewall, dnsmasq, and the removal of the SSH agent sockets of VS Code |
| `init-firewall.sh` | the firewall and the dnsmasq configuration |
| `access.sh` | the checks at start |
| `allowlist` | the domains the agents reach by default |
| `settings/` | the managed settings of Claude Code, opencode and Codex, and `secret-paths`, the files the agents must not read |
| `trufflehog-exclude` | the paths the secret scan skips |
| `SANDBOX.md` | the rules of the sandbox, in the instructions of the agents |
| `first-start.sh`, `initialize.sh` | prepare the Maven and npm dependencies once per container |
| [`../glaipnir/`](../glaipnir/README.md) | glaipnir, to run the agents in a microVM |
