#!/bin/bash

# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: Apache-2.0

# Runs on the host before the container starts (initializeCommand): the Weblate
# key directory, which devcontainer.json mounts, then what the Feature prepares.

set -euo pipefail

# The Weblate key (see README.md), empty when there is none
mkdir --parents "$HOME/.config/uyuni-sandbox/weblate"

exec "$(dirname "$0")/../features/agent-sandbox/prepare-host.sh" "$@"
