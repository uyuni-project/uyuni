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
[glaipnir](../glaipnir/README.md), with the pros, the cons and what to do and
not to do with each, see [the overview](../README.md).

## How to use it

### 1. Prepare the host

- Linux with docker 20.10 or later, or podman 4.7 or later (rootless works),
  and the devcontainer CLI or VS Code with Dev Containers.
- A checkout of the repository: a clone or a linked worktree.
- For Claude Code and opencode, the Bedrock credentials ([Models](#models)).
  At SUSE, request the access to the models through the internal AI page, and
  follow the AI assistant policy and its training. Without SUSE credentials,
  opencode can use another provider or a local Ollama
  ([Other providers for opencode](#other-providers-for-opencode)).
- For the Java tests, the test database on the host, when you need it:

  ```bash
  make -C java -f Makefile.docker confighost podmanrun
  ```

### 2. Start the sandbox

In VS Code: "Dev Containers: Open Folder in Container...", the checkout, then
"Uyuni Sandbox"; later, open it again from the list of recent folders. Opening
the folder locally first runs your git there (see [Limits](#limits)). With the
CLI, from the checkout:

```bash
devcontainer up --workspace-folder . --config .devcontainer/sandbox/devcontainer.json
devcontainer exec --workspace-folder . --config .devcontainer/sandbox/devcontainer.json bash
```

With podman, add `--docker-path podman` to both commands.

The image is built on your machine, from the one the "pre-built devcontainer"
workflow publishes (`ghcr.io/uyuni-project/uyuni/devcontainer-sandbox`): with
docker, only the layers your build options change are built.

At every start the firewall is set up and `access.sh` prints its checks, one
`PASS` or `FAIL` line each; the start stops at the first failed step. The
first start then prepares the Maven and npm dependencies, which takes a few
minutes.

### 3. Work with the agents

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
  one from a handover document (the `handover` skill). Both agents use Sonnet
  by default: switch to Opus (`/model` in Claude Code) only for hard problems.
  Every MCP server sends its tool descriptions with every request, so the
  sandbox has none: add one only when a task needs it.

### 4. Build and test

The commands of `AGENTS.md` and of the skills work as in any checkout:

```bash
mvn -f java package                                      # Java
mvn -f java/core test -DskipTests=false -Dtest=<Class>  # Java tests, database on the host
npm --prefix web run build                               # frontend
python/linting/lint.sh -l <files>                        # Python lint
python3 -m pytest python/test/unit/                      # Python unit tests
reuse lint                                               # licensing
```

For the Java tests, `make -C java -f Makefile.docker confighost` writes
`java/buildconf/test/rhn.conf` for the database on the host; the firewall lets
only its port, 5432, through to the host. To let the agents query another
database on the host, for example the one of a server, add its port:
`SANDBOX_HOST_PORTS=5432,<port>` ([Configuration](#configuration)).

### 5. Commit on the host

Git is read-only in the sandbox ([What the sandbox
protects](#what-the-sandbox-protects)): the agents change the files and hand
over the commits (files and messages), the push command and the pull request
text, as the skills say. On the host:

1. Review the changes: `git status`, `git diff`.
2. Commit them, signed, with the commands they handed over.
3. Push and open the pull request.

### 6. Work on other branches: worktrees

Create the worktrees on the host, under `.worktrees/` (ignored by git), and
the agents work in them in the sandbox:

```bash
git worktree add .worktrees/<name> -b <name> <start>
```

The workspace is mounted at its host path, so these worktrees work on both
sides. A worktree per task also keeps the agents away from your main
checkout. You can also open a linked worktree itself in the sandbox: its
repository is mounted read-only as well. The `uyuni-porting` skill ports
changes to the release branches this way.

### 7. Translations

The "Sync translations with Weblate" workflow keeps Weblate and `master` in
sync without manual steps. When it fails on a merge conflict, the
`uyuni-translations` skill gives you the commands of the merge and resolves
the conflicts in the files.

### 8. Network

By default the agents reach only the domains of `allowlist` and their
subdomains: the registries, GitHub, the VS Code marketplace, SonarQube Cloud
and Bedrock. Other names do not resolve. The variables of the firewall apply
when the container is created: set them in the environment of the host (in
VS Code, the environment VS Code starts from), then rebuild the container:

```bash
# more domains, separated by commas
SANDBOX_ALLOW_DOMAINS=docs.python.org devcontainer up --workspace-folder . --config .devcontainer/sandbox/devcontainer.json
# the whole internet, still without the host, the local networks and SSH
SANDBOX_ALLOW_INTERNET=true devcontainer up --workspace-folder . --config .devcontainer/sandbox/devcontainer.json
```

The first start prepares the Java dependencies, among them openSUSE packages
from the mirror download.opensuse.org picks for you, which the allowlist
cannot know: add the mirror the log names to `SANDBOX_ALLOW_DOMAINS`, or start
once with `SANDBOX_ALLOW_INTERNET=true`. The packages stay in the
`uyuni-sandbox-m2` volume, so later starts need no mirror.

### 9. Update and clean up

- The agents are installed at build time: "Rebuild Without Cache" in VS Code,
  or `devcontainer up --build-no-cache ...`, takes the latest versions. Pin
  them with `SANDBOX_CLAUDE_CODE_VERSION`, `SANDBOX_OPENCODE_VERSION` and
  `SANDBOX_TRUFFLEHOG_VERSION`.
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
| `FAIL: The firewall could not be set up` | `docker logs <container>` shows why, often a wrong `SANDBOX_*` value; nothing else starts until it is fixed |
| `Could not resolve host` | the domain is not in the allowlist: add it to `SANDBOX_ALLOW_DOMAINS` and rebuild the container ([Network](#8-network)) |
| `FAIL: VS Code set up its git credential helper` | set `"dev.containers.gitCredentialHelperConfigLocation": "none"` and `"dev.containers.copyGitConfig": false` in your VS Code user settings, then rebuild the container |
| Maven: `Could not find artifact org.glassfish.web:jakarta.servlet.jsp.jstl:jar:3.0.2-SNAPSHOT` | `java/pom.xml` asks for a version a fresh Maven repository does not have; until the fix is merged, use `3.0.2` there |
| `INFO: Nothing listens at ...:5432` | start the test database on the host (step 1) |
| `FAIL: Host port blocked at ...` | the database answers on another address than `host.containers.internal`; check `getent hosts host.containers.internal` |
| no name resolves after the host changed network | restart the container: it keeps the DNS servers of the network it started on |
| Claude Code or opencode: expired token | run `bedrock login` on the host again ([Models](#models)) |
| SonarQube for IDE: `Not authorized` in its log, no rules of SonarQube Cloud | the token VS Code keeps for the `uyuni-project` connection is missing or expired; outside the sandbox the extension goes on with the rules it synchronized before, so it shows here first. Create a token on SonarQube Cloud (My Account, Security) and paste it in the connection: "Generate Token" cannot reach the extension in the container |
| `Read-only file system` from git | git is read-only in the sandbox: run the command on the host |
| `ERROR importing cache manifest from ghcr.io/...` during the build | harmless: the published image is not there yet, the build goes on without it |

## Where to run the skills

The skills are instructions for the agents, in `.agents/skills`: they work
wherever an agent works on this checkout, on your host or in the sandbox. In
the sandbox, git and what needs credentials or the SUSE network are left to
you, on the host: the skills that change code end with the commands to run
there and the text of the pull request.

| Skill | In the sandbox | On your host |
| --- | --- | --- |
| `run-*`, `write-changelog`, `check-reuse-licensing` | all (Java tests: database on the host) | all |
| `uyuni-contributing` | the change, the checks, the commit messages, the pull request text | create the branch, commit, push, open the pull request |
| `uyuni-porting` | conflicts and adaptations in the worktree, Python, frontend, REUSE and changelog checks | fetch `SUSE/spacewalk`, worktree, cherry-picks, Java build and tests of `Manager-X.Y` (SUSE network), push |
| `uyuni-review`, `secure-code-review` | all, reading public pull requests | post the comment |
| `uyuni-translations` | the conflicts of the manual merge | start the workflow, merge, run the script, push to `master-weblate` |
| `deploy-to-server` | the build and the deploy commands | the deploy, to a remote server such as sumaform's; in the server devcontainer, by hand |
| `handover` | all | all |

Claude Code and opencode also have a `security-review` subagent
(`.claude/agents`, `.opencode/agents`) that follows `secure-code-review` and
cannot edit files.

When you write or change a skill, check it with
[skill-doctor](https://github.com/amaljithkuttamath/skill-doctor), a Claude
Code plugin:

```bash
claude plugin marketplace add amaljithkuttamath/skill-doctor
claude plugin install skill-doctor@skill-doctor-marketplace
```

Then `/skill-doctor:skill-doctor` in Claude Code writes a report ("I just
want a health check"), and `/skill-doctor:treat` applies the fixes. Keep only
the fields of the Agent Skills specification and plain instructions: opencode
does not support the features only Claude Code has, such as hooks.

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
devcontainer up --workspace-folder . --config .devcontainer/sandbox/devcontainer.json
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
devcontainer up --workspace-folder . --config .devcontainer/sandbox/devcontainer.json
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
  LAN, the VPN, cloud metadata), SSH and IPv6 are blocked.
- **No way to root**: the agents run as `node`, without sudo.
  no-new-privileges keeps setuid programs from giving root, and the container
  keeps only the capabilities root needs at the start: NET_ADMIN and NET_RAW
  for the firewall, FOWNER to remove the SSH agent sockets of VS Code. The
  firewall, the agents, their managed settings and instructions belong to
  root. A process limit stops runaway processes, and no Docker or podman
  socket is mounted.
- **Files that run on the host**: the repository and `.devcontainer` are
  mounted read-only, also for a linked worktree (`prepare-host.sh`). Git on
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
  read-only repository, `.devcontainer` and `/inputs`, and secrets in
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
- With the allowlist, an injected agent can send what it reads only to the
  allowlisted services, which need credentials the sandbox does not have to
  store anything; with `SANDBOX_ALLOW_INTERNET=true`, anywhere.
- What the agents read goes to the model provider, the files of `/inputs`
  included.
- A container shares the kernel of the host, so a kernel bug can let a
  process out; [glaipnir](../glaipnir/README.md) runs the agents in a microVM.

## Configuration

Set these in the environment of the host before the container is created
(Rebuild Container in VS Code), or before building, for the build options.

| Variable | Default | Effect |
| --- | --- | --- |
| `SANDBOX_ALLOW_INTERNET` | `false` | `true`: the whole internet instead of the allowlist |
| `SANDBOX_ALLOW_DOMAINS` | | more domains the sandbox can reach, separated by commas |
| `SANDBOX_HOST_PORTS` | `5432` | the ports of the host the sandbox can reach, separated by commas |
| `SANDBOX_ALLOW_NETWORKS` | | private networks the sandbox can reach, as CIDRs separated by commas |
| `SANDBOX_AWS_REGION` | `us-west-2` | Bedrock region (build) |
| `SANDBOX_CLAUDE_MODEL` | `us.anthropic.claude-sonnet-5-5` | main model of Claude Code and opencode (build) |
| `SANDBOX_CLAUDE_OPUS_MODEL` | `us.anthropic.claude-opus-5-5` | Opus model of Claude Code (build) |
| `SANDBOX_CLAUDE_HAIKU_MODEL` | `us.anthropic.claude-haiku-5-5` | Haiku model of Claude Code (build) |
| `SANDBOX_OPENCODE_PROVIDERS` | `amazon-bedrock` | the providers opencode may use, separated by commas, `*` for any (build) |
| `SANDBOX_OPENCODE_MODEL` | | the default model of opencode, as `provider/model` (build) |
| `SANDBOX_OLLAMA_MODELS` | | models of an Ollama on the host, separated by commas (build) |
| `UYUNI_INPUTS` | `~/uyuni-inputs` | the directory of the host mounted read-only at `/inputs` |
| `SANDBOX_CLAUDE_CODE_VERSION`, `SANDBOX_OPENCODE_VERSION`, `SANDBOX_TRUFFLEHOG_VERSION` | `latest` | versions of the agents and of trufflehog (build) |

## Files

| File | Purpose |
| --- | --- |
| `Containerfile` | stages `toolchain`, `sandbox` (this devcontainer) and `server` (`../server`) |
| `prepare-host.sh` | runs on the host before the start: the Bedrock and inputs directories, the read-only git mounts |
| `sandbox-start` | the command of the container, run as root: the firewall, dnsmasq, and the removal of the SSH agent sockets of VS Code |
| `init-firewall.sh` | the firewall and the dnsmasq configuration |
| `access.sh` | the checks at start |
| `allowlist` | the domains the agents reach by default |
| `settings/` | the managed settings of Claude Code and opencode |
| `sudoers` | replaces the openSUSE default, which lets every user run any command with the root password |
| `trufflehog-exclude` | the paths the secret scan skips |
| `SANDBOX.md` | the rules of the sandbox, in the instructions of the agents |
| `first-start.sh`, `initialize.sh` | prepare the Maven and npm dependencies once per container |
| [`../glaipnir/`](../glaipnir/README.md) | glaipnir, to run the agents in a microVM |
