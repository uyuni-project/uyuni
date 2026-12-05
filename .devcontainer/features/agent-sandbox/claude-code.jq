# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: Apache-2.0

# $paths: the globs of secret-paths
($secrets | split("\n") | map(select(. != "" and (startswith("#") | not)))) as $paths |
.env += {AWS_REGION: $region, ANTHROPIC_MODEL: $sonnet, ANTHROPIC_DEFAULT_SONNET_MODEL: $sonnet,
  ANTHROPIC_DEFAULT_OPUS_MODEL: $opus, ANTHROPIC_DEFAULT_HAIKU_MODEL: $haiku} |
.permissions.deny = [$paths[] as $path | ("Read", "Edit", "Write") | "\(.)(\($path))"]
