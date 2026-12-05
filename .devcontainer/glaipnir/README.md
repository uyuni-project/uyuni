<!--
SPDX-FileCopyrightText: 2026 SUSE LLC

SPDX-License-Identifier: Apache-2.0
-->

# glaipnir for Uyuni

[glaipnir](https://github.com/val4oss/ai-agents-sandbox) runs AI agents with
rootless podman in a microVM (libkrun), from a terminal. The files here run it
with Claude Code and opencode on Amazon Bedrock and most of the Uyuni
toolchain (no Ant, rpmlint, reuse or Ruby), in a clone of your checkout that only the agents use. To choose
between glaipnir, the sandbox and the server, see [the overview](../README.md).

## Before you start

- Install glaipnir from the OBS project `home:vlefebvre`, with podman, passt,
  crun, libkrun 1.18 or later and libkrunfw 5 or later (see its README).
- The microVM needs KVM and your user in the `kvm` group
  (`sudo usermod -aG kvm $USER`, then log in again). Without them, glaipnir
  runs a plain container, which isolates less.
- For Claude Code, put the Bedrock profile `bedrock` in `~/.aws`. glaipnir
  mounts `~/.aws/config`, `credentials` and `sso/cache` read-only, and no
  other place: the agents can read every profile there.
- Without that profile, for example without SUSE credentials, the script
  starts glaipnir without AWS, and opencode uses the providers you set up for
  it on your host: an API key, a GitHub Copilot sign-in, or an Ollama on your
  machine. glaipnir copies that configuration at its first run (see
  [What glaipnir shares](#what-glaipnir-shares-with-the-agents)); for Ollama,
  use the address of your host, not `localhost`.

## Run

From your checkout, a clone or a linked worktree:

```bash
.devcontainer/glaipnir/run
```

The first time, the script creates `<checkout>-glaipnir` with
`git clone --no-local` and your git identity, and builds the image of glaipnir
with the packages of `glaipnir.conf`: otherwise glaipnir runs its prebuilt
image, without the Uyuni toolchain. glaipnir names its image after the agents,
whatever the project, so the script stops when the image it finds has no Maven:
it was built for another project, and `glaipnir clean claude opencode --image`
removes it. Then glaipnir opens a shell in the clone, where you start `claude`
or `opencode`. The options after `run` go to
`glaipnir run`, for example `-v`.

## Bring the work back

The agents commit in the clone. Fetching runs nothing of the clone: from your
checkout, for example `uyuni` next to `uyuni-glaipnir`, with `<base>` the
commit the branch starts from:

```bash
git fetch ../uyuni-glaipnir <branch>
git log -p <base>..FETCH_HEAD          # review
git switch -c <branch> <base>
git cherry-pick <base>..FETCH_HEAD     # the commits, signed by you
```

At every start, `run-hook.sh` writes an `AGENTS_CUSTOM.md` in the clone,
which git ignores and `AGENTS.md` follows: it tells the agents to commit there
and to hand over these commands. Delete the clone to start again from your
checkout.

## Give files to the agents

Put the files you want the agents to analyze, such as a supportconfig or logs,
in `~/uyuni-inputs`, or in the directory `UYUNI_INPUTS` names (not a hidden
one, which glaipnir refuses). The script creates it and mounts it read-only at
`/inputs`: the agents unpack copies in the sandbox, and cannot change the
files. Give only files you may send to the model provider, without passwords
or keys, and remove them when you are done: glaipnir has no allowlist, so an
agent can also send what it reads elsewhere.

## Why a clone

glaipnir mounts the workspace read-write, `.git` included, and cannot make a
part of it read-only: it refuses hidden directories as read-only mounts. Git
on the host runs the hooks and the settings it finds in `.git`, such as
`core.fsmonitor`, at your next `git status`, in your editor or in your shell
prompt, and none of it shows in a diff. In a clone that only the agents use,
that never happens, as long as you:

- never run git in it on the host, open it in an editor, or enter it with a
  shell whose prompt runs git;
- run the script of your checkout, never the one of the clone: the agents can
  change it and its configuration;
- do not run plain `glaipnir` in a checkout an agent worked on: it reads the
  `.glaipnir.conf` of the workspace, where an agent can add directories and
  commands of your host. The script passes the `glaipnir.conf` of your
  checkout instead.

## What glaipnir shares with the agents

- `~/.aws/config`, `credentials` and `sso/cache`, read-only, with every
  profile and session in them.
- From its first run, a copy of your `~/.agents`, `~/.claude`,
  `~/.claude.json`, `~/.config/opencode` and `~/.local/share/opencode`, with
  the logins and the sessions of all your projects, kept in
  `~/.cache/glaipnir/agents-mount` for all its workspaces. The run hook puts
  the settings of Uyuni in the shell of the sandbox only, not in these copies.
- The internet, without your VPN: there is no allowlist.

glaipnir names its image and its container after the agents only: other
projects with Claude Code and opencode in glaipnir use the same ones. Without
the microVM, it resumes the stopped container, with the workspace it was
created for: run `glaipnir clean claude opencode` before you switch.

## Update

Build the image again when `glaipnir.conf` changes, and to update the agents
and the packages:

```bash
glaipnir build claude opencode --conf .devcontainer/glaipnir/glaipnir.conf
```

## Files

| File | Purpose |
| --- | --- |
| `run` | creates the clone, builds the image the first time, starts glaipnir with Bedrock when the profile exists and with the files of `/inputs` |
| `glaipnir.conf` | the agents, the Bedrock profile, and the repositories and packages of the toolchain |
| `run-hook.sh` | runs in the sandbox at every start: the models, the opencode configuration, `AGENTS_CUSTOM.md` |
