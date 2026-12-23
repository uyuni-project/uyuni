# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: Apache-2.0

# $paths: the globs of secret-paths
($secrets | split("\n") | map(select(. != "" and (startswith("#") | not)))) as $paths |
.permissions.deny += [$paths[] as $path | ("Read", "Edit") | "\(.)(\($path))"]
