#!/bin/sh

# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: Apache-2.0

# glaipnir runs this hook (see ./run) in the sandbox at every start, as its
# user, before the shell. With Bedrock, glaipnir passes CLAUDE_CODE_USE_BEDROCK,
# AWS_PROFILE and AWS_REGION; the hook adds the models of the sandbox
# devcontainer and the opencode configuration to the shells of this sandbox
# only, because the agent configuration glaipnir mounts is shared by all its
# workspaces. It also tells the agents how to hand their work over from the
# clone.

set -eu

sonnet=eu.anthropic.claude-sonnet-5-5
opus=eu.anthropic.claude-opus-5-5
haiku=eu.anthropic.claude-haiku-5-5

# For opencode 1, the opencode-ai package glaipnir installs
if [ -n "${AWS_PROFILE:-}" ]; then
    mkdir -p "$HOME/.uyuni"
    cat > "$HOME/.uyuni/opencode.json" <<EOF
{
  "\$schema": "https://opencode.ai/config.json",
  "model": "amazon-bedrock/$sonnet",
  "provider": {
    "amazon-bedrock": {
      "options": { "profile": "$AWS_PROFILE", "region": "${AWS_REGION:-eu-central-1}" },
      "models": { "$sonnet": { "name": "Claude Sonnet (Bedrock)" } }
    }
  },
  "autoupdate": false
}
EOF
fi

marker="# >>> uyuni >>>"
if ! grep -q -F "$marker" "$HOME/.bashrc" 2>/dev/null; then
    {
        printf '\n%s\n' "$marker"
        echo "export CLAUDE_CODE_DISABLE_NONESSENTIAL_TRAFFIC=1"
        if [ -n "${AWS_PROFILE:-}" ]; then
            echo "export ANTHROPIC_MODEL=$sonnet"
            echo "export ANTHROPIC_DEFAULT_SONNET_MODEL=$sonnet"
            echo "export ANTHROPIC_DEFAULT_OPUS_MODEL=$opus"
            echo "export ANTHROPIC_DEFAULT_HAIKU_MODEL=$haiku"
            echo "export OPENCODE_CONFIG=\"\$HOME/.uyuni/opencode.json\""
        fi
    } >> "$HOME/.bashrc"
fi

# Ignored by git; AGENTS.md follows it
workspace=${AI_WORKSPACE:-$HOME/workspace}
clone=$(basename "$workspace")
rm -f "$workspace/AGENTS_CUSTOM.md"
cat > "$workspace/AGENTS_CUSTOM.md" <<EOF
# glaipnir

You run in glaipnir, in \`$clone\`, a clone of the user's checkout that only
the agents use. The user never runs git in it, because git on the host would
run the hooks and settings of its \`.git\`, which you can change.

- When the user asks for commits, create them here on a branch, and do not
  push.
- Instead of the git commands of the skills, hand over the ones the user runs
  in their checkout, next to this clone, where \`<base>\` is the commit ID the
  branch starts from: \`git fetch ../$clone <branch>\`,
  \`git log -p <base>..FETCH_HEAD\` to review the commits,
  \`git switch -c <branch> <base>\` and \`git cherry-pick <base>..FETCH_HEAD\`,
  which signs them; then the push and the pull request text of the skill.
- The files the user gives you, such as a supportconfig or logs, are in
  \`/inputs\`, read-only. Unpack or copy them under \`~/work\`, never into the
  repository, and do not copy secrets or personal data from them into files,
  commits or messages.
EOF
