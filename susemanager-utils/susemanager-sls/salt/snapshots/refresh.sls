# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: Apache-2.0

{%- from "snapshots/inventory.sls" import configured, inventory with context %}

{%- if configured %}
{{ inventory() }}
{%- else %}
snapper-list-snapshots:
  test.fail_without_changes:
    - name: Snapper is not configured for the Btrfs root filesystem.
{%- endif %}
