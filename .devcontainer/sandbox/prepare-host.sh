#!/bin/bash

# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: Apache-2.0

# Runs on the host before the container starts (initializeCommand) and prepares
# the mounts of devcontainer.json in ~/.cache/uyuni-sandbox.
# It never runs git on the workspace: git runs what it finds in the repository.
#
# In a linked worktree, .git is a file that points to the repository outside the
# workspace: the repository is mounted at /var/lib/sandbox/git, and the
# container gets a .git file that points there.

set -euo pipefail

workspace=$1
state="$HOME/.cache/uyuni-sandbox/workspaces$workspace"

# Credentials for the AI provider, empty when it needs none
mkdir -p "$HOME/.config/uyuni-sandbox/credentials"

# Files for the agents, mounted read-only at /inputs
inputs=${UYUNI_INPUTS:-$HOME/uyuni-inputs}
mkdir -p "$inputs"

mkdir -p "$state"
rm -f "$state/inputs"
ln -s "$(realpath "$inputs")" "$state/inputs"

# A worktree inside the workspace would be writable in the container, and git
# and a rebuild on the host run its .git file and .devcontainer
check_worktrees() {
    local file path dir ws
    ws=$(realpath "$workspace")
    for file in "$1"/worktrees/*/gitdir; do
        [ -f "$file" ] || continue
        path=$(<"$file")
        [[ "$path" == /* ]] || path="$(dirname "$file")/$path"
        dir=$(dirname "$path")
        [ -d "$dir" ] || continue
        dir=$(realpath "$dir")
        case "$dir" in
            "$ws"/*)
                echo "ERROR: The worktree $dir is inside $workspace, where the agents" \
                    "could change it. Move it out with git worktree move." >&2
                exit 1
                ;;
        esac
    done
}

rm -f "$state/dotgit" "$state/repository"
if [ -d "$workspace/.git" ]; then
    check_worktrees "$workspace/.git"
    ln -s "$workspace/.git" "$state/dotgit"
    ln -s "$workspace/.git" "$state/repository"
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
check_worktrees "$common"

case "$gitdir" in
    "$common") inside="" ;;
    "$common"/*) inside="/${gitdir#"$common"/}" ;;
    *)
        echo "ERROR: $gitdir is outside the repository $common" >&2
        exit 1
        ;;
esac

ln -s "$common" "$state/repository"
echo "gitdir: /var/lib/sandbox/git$inside" > "$state/dotgit"
