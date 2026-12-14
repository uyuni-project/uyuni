#!/usr/bin/env bash
# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: GPL-2.0-only
set -e

MANAGER_COMPLETE="/var/spacewalk/.MANAGER_SETUP_COMPLETE"
INIT_PENDING="/var/run/uyuni-init-pending"

# Preserve existing Postfix myhostname (including unset) on upgrades and restarts.
if [ -e "${MANAGER_COMPLETE}" ] && { [ ! -e "${INIT_PENDING}" ] || [ "${MANAGER_COMPLETE}" -ot "${INIT_PENDING}" ]; }; then
    exit 0
fi

# Update postfix hostname only when hostname is provided and not already configured
if [ -n "${UYUNI_HOSTNAME:-}" ] && [ -z "$(postconf -n myhostname 2>/dev/null)" ]; then
    postconf -e "myhostname=${UYUNI_HOSTNAME}"
fi
