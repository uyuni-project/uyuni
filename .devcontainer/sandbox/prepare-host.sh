#!/bin/bash

# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: Apache-2.0

# Runs on the host before the container starts (initializeCommand) and prepares
# the mounts of devcontainer.json in ~/.cache/uyuni-sandbox.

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
