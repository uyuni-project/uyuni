<!--
SPDX-FileCopyrightText: 2026 SUSE LLC

SPDX-License-Identifier: Apache-2.0
-->

# Sandbox for AI agents (Dev Container Feature)

The part of the [sandbox devcontainer](../../sandbox/README.md) that does not
depend on the project: Claude Code and opencode behind a firewall, without
root, credentials or write access to `.git`. A repository adds its toolchain
and what is specific to it, and installs the Feature on top.

## What it does

- **At build:** installs the agents (as root, so that the agents cannot change
  them), trufflehog, the firewall tools and the managed settings of Claude Code
  and opencode (Bedrock; `secret-paths` lists what they must not read).
- **At start:** `sandbox-start` (the entrypoint, as root) sets up the firewall
  and dnsmasq; `access.sh` then checks what the sandbox protects.
- **Container options:** the capabilities root needs at the start,
  no-new-privileges, `init`, the mounts (read-only `.git`, `.devcontainer`,
  `.worktrees` and `/inputs`, the Bedrock profile, the volumes of the agents),
  the git settings without credentials and the VS Code extensions of the
  agents.

Needs an openSUSE image (it installs with `zypper`) with the user `node`
(created with uid 1000 when missing).

## Use it

```jsonc
// .devcontainer/<name>/devcontainer.json
{
  "build": { "dockerfile": "Containerfile", "context": ".." },
  "features": { "../features/agent-sandbox": { "awsRegion": "eu-central-1" } },
  "initializeCommand": ["bash", "${localWorkspaceFolder}/.devcontainer/features/agent-sandbox/prepare-host.sh", "${localWorkspaceFolder}"],
  "runArgs": ["--add-host=host.containers.internal:host-gateway", "--cap-drop=ALL", "--pids-limit=8192"],
  "overrideCommand": false,
  "containerUser": "root",
  "remoteUser": "node",
  "remoteEnv": { "SSH_AUTH_SOCK": "" },
  "containerEnv": {
    "SANDBOX_ALLOW_INTERNET": "${localEnv:SANDBOX_ALLOW_INTERNET:false}",
    "SANDBOX_ALLOW_DOMAINS": "${localEnv:SANDBOX_ALLOW_DOMAINS}",
    "SANDBOX_HOST_PORTS": "${localEnv:SANDBOX_HOST_PORTS}",
    "SANDBOX_ALLOW_NETWORKS": "${localEnv:SANDBOX_ALLOW_NETWORKS}"
  },
  "workspaceMount": "source=${localWorkspaceFolder},target=${localWorkspaceFolder},type=bind,consistency=delegated",
  "workspaceFolder": "${localWorkspaceFolder}"
}
```

A Feature cannot set `runArgs`, `containerUser`, `remoteUser`, `overrideCommand`,
`initializeCommand`, the workspace mount, or variables of the host environment
in its `containerEnv`: the repository keeps those lines. `access.sh` fails
when what it protects is missing, for example the capabilities.

The Containerfile of the repository may copy, before the Feature is installed:

| Folder | Content |
| --- | --- |
| `/etc/agent-sandbox/allowlist.d/` | files of domains, one per line, allowed on top of `allowlist` |
| `/etc/agent-sandbox/instructions.d/` | `*.md` files, added to the rules `SANDBOX.md` the agents read |

## Use it from another repository

The Feature is published to `ghcr.io/uyuni-project/uyuni/agent-sandbox` by the
workflow "Publish the devcontainer Features" when `version` changes in
`devcontainer-feature.json` (tags `0.1.0`, `0.1`, `0` and `latest`). Use the
major version:

```jsonc
"features": { "ghcr.io/uyuni-project/uyuni/agent-sandbox:0": { "awsRegion": "eu-central-1" } }
```

The rest of the configuration above is the same, with one difference: the
host cannot run `prepare-host.sh` from a published Feature, and it runs on the
host before the container is built. Copy it from this folder into the
repository and point `initializeCommand` at the copy. The first publication makes a
private package: a maintainer sets its visibility to public in the package
settings, and links it to the repository.

## Options

| Option | Default | Effect |
| --- | --- | --- |
| `awsRegion` | `eu-central-1` | Bedrock region |
| `claudeModel`, `claudeOpusModel`, `claudeHaikuModel` | `eu.anthropic.claude-*-5-5` | models of Claude Code (the first is also the one of opencode) |
| `opencodeProviders` | `amazon-bedrock` | providers opencode may use, separated by commas, `*` for any |
| `opencodeModel` | | default model of opencode, `provider/model` |
| `ollamaModels` | | models of an Ollama on the host, separated by commas |
| `claudeCodeVersion`, `opencodeVersion`, `trufflehogVersion` | `latest` | versions |

The firewall policy, the Bedrock profile and the inputs folder are described in
the [sandbox README](../../sandbox/README.md#configuration).

## Files

| File | Purpose |
| --- | --- |
| `devcontainer-feature.json`, `install.sh` | the Feature |
| `sandbox-start`, `init-firewall.sh` | the entrypoint and the firewall |
| `access.sh` | the checks at start |
| `prepare-host.sh` | on the host before the start: the Bedrock and inputs directories, the AWS sign-in endpoints, `.worktrees`, the read-only git mounts |
| `allowlist`, `SANDBOX.md` | the domains and the rules of every project |
| `claude-code.json`, `opencode.json`, `*.jq`, `secret-paths` | the managed settings, the programs that fill in the options, and the files the agents must not read |
| `sudoers`, `trufflehog-exclude` | replaces the openSUSE sudoers; the paths the secret scan skips |
