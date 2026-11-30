#!/bin/bash

# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: Apache-2.0

# Prepares the Maven and npm dependencies once per container, with the script
# of dev-single. It runs after the firewall, because npm install runs the
# scripts of the packages.

marker="$HOME/.cache/sandbox/dependencies-ready"
[ -e "$marker" ] && exit 0

if /usr/local/lib/uyuni/initialize.sh "$1"; then
    mkdir --parents "$(dirname "$marker")"
    touch "$marker"
else
    echo "WARNING: Preparing the dependencies failed, run $0 $1 again." \
        "With the allowlist, the openSUSE packages of the Java build come from the" \
        "mirror download.opensuse.org redirects to, which the log above names: add" \
        "it to SANDBOX_ALLOW_DOMAINS, or start once with SANDBOX_ALLOW_INTERNET=true."
fi
