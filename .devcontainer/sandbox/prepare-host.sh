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

# The AWS sign-in endpoints of the regions the Bedrock profile names, which the
# firewall allows. The profile is read here because root, without
# capabilities, cannot read files that belong to node
regions=$(sed -n -E 's/^[[:space:]]*(sso_)?region[[:space:]]*=[[:space:]]*([a-z]{2}(-[a-z]+)+-[0-9]+)[[:space:]]*$/\2/p' \
    "$HOME/.config/uyuni-sandbox/bedrock/.aws/config" 2>/dev/null | sort -u || true)
{
    [ -z "$regions" ] || echo sts.amazonaws.com
    for region in $regions; do
        printf '%s\n' "portal.sso.$region.amazonaws.com" "oidc.$region.amazonaws.com" "sts.$region.amazonaws.com"
    done
} > "$state/aws-domains"
# Root, without capabilities, reads it as "other", whatever the umask is
chmod 0644 "$state/aws-domains"
