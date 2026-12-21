# SPDX-FileCopyrightText: 2026 Jamal Raza Ansari <asjamalraza@gmail.com>
#
# SPDX-License-Identifier: Apache-2.0

{%- from "snapshots/inventory.sls" import configured, inventory with context %}
{%- set number = pillar.get('snapshot_number') %}

snapper-delete-snapshots:
{%- if not configured %}
  test.fail_without_changes:
    - name: Snapper is not configured for the Btrfs root filesystem.
{%- elif number is not number or number is sameas true
      or not 0 < number <= 4294967295 or number != number | int %}
  test.fail_without_changes:
    - name: Invalid snapshot number.
{%- else %}
{%-   if number in salt['snapper.list_snapshots'](config='root') | map(attribute='id') %}
  # Snapper rejects active and next-boot snapshots at deletion time.
  module.run:
    - name: snapper.delete_snapshot
    - config: root
    - snapshots_ids: [{{ number | int }}]
    - require_in:
      - cmd: snapper-list-snapshots
{%-   else %}
  test.nop:
    - name: Snapshot {{ number | int }} is already absent.
{%-   endif %}

{{ inventory(optional=true) }}
{%- endif %}
