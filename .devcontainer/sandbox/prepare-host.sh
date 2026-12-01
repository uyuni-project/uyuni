#!/bin/bash

# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: Apache-2.0

# Runs on the host before the container starts (initializeCommand) and
# prepares what devcontainer.json mounts from ~/.cache/uyuni-sandbox. It reads
# the .git of the workspace without running git there.
#
# The repository is mounted read-only, because git on the host runs what it
# finds there. In a linked worktree, .git is a file that points to the
# repository outside the workspace: the repository is mounted at
# /var/lib/sandbox/git, and the container gets a .git file that points there.

set -euo pipefail

workspace=$1
state="$HOME/.cache/uyuni-sandbox/workspaces$workspace"

# The Bedrock credentials (see README.md), empty when Bedrock is not used
mkdir --parents "$HOME/.config/uyuni-sandbox/bedrock/.aws"

# The files the user gives the agents (see README.md), read-only at /inputs
inputs=${UYUNI_INPUTS:-$HOME/uyuni-inputs}
mkdir --parents "$inputs"

mkdir --parents "$state"
rm --force "$state/dotgit" "$state/repository" "$state/inputs"
ln --symbolic "$(realpath "$inputs")" "$state/inputs"

if [ -d "$workspace/.git" ]; then
    ln --symbolic "$workspace/.git" "$state/dotgit"
    ln --symbolic "$workspace/.git" "$state/repository"
    exit 0
fi

if [ ! -f "$workspace/.git" ]; then
    echo "ERROR: $workspace is not a git checkout" >&2
    exit 1
fi

gitdir=$(sed -n 's/^gitdir: //p' "$workspace/.git")
[[ "$gitdir" == /* ]] || gitdir="$workspace/$gitdir"
gitdir=$(realpath "$gitdir")
common=$gitdir
if [ -f "$gitdir/commondir" ]; then
    common=$(<"$gitdir/commondir")
    [[ "$common" == /* ]] || common="$gitdir/$common"
    common=$(realpath "$common")
fi

case "$gitdir" in
    "$common") inside="" ;;
    "$common"/*) inside="/${gitdir#"$common"/}" ;;
    *)
        echo "ERROR: $gitdir is outside the repository $common" >&2
        exit 1
        ;;
esac

ln --symbolic "$common" "$state/repository"
echo "gitdir: /var/lib/sandbox/git$inside" > "$state/dotgit"
