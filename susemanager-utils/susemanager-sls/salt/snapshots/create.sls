# SPDX-FileCopyrightText: 2026 Jamal Raza Ansari <asjamalraza@gmail.com>
#
# SPDX-License-Identifier: Apache-2.0

{%- from "snapshots/inventory.sls" import configured, inventory with context %}
{%- set description = pillar.get('snapshot_description', '') %}

snapper-create-snapshot:
{%- if not configured %}
  test.fail_without_changes:
    - name: Snapper is not configured for the Btrfs root filesystem.
{%- elif description is not string or description | length > 255 or '\x00' in description %}
  test.fail_without_changes:
    - name: Invalid snapshot description.
{%- else %}
  module.run:
    - name: snapper.create_snapshot
    - config: root
    - description: {{ description | trim | yaml_dquote }}
    - cleanup_algorithm: ''
    - require_in:
      - cmd: snapper-list-snapshots

{{ inventory(optional=true) }}
{%- endif %}
