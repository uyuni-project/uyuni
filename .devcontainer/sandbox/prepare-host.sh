#!/bin/bash

# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: Apache-2.0

# Runs on the host before the container starts (initializeCommand) and
# prepares what devcontainer.json mounts from ~/.cache/uyuni-sandbox.

set -euo pipefail

workspace=$1
state="$HOME/.cache/uyuni-sandbox/workspaces$workspace"

# The Bedrock credentials (see README.md), empty when Bedrock is not used
mkdir --parents "$HOME/.config/uyuni-sandbox/bedrock/.aws"

# The files the user gives the agents (see README.md), read-only at /inputs
inputs=${UYUNI_INPUTS:-$HOME/uyuni-inputs}
mkdir --parents "$inputs"

mkdir --parents "$state"
rm --force "$state/inputs"
ln --symbolic "$(realpath "$inputs")" "$state/inputs"
