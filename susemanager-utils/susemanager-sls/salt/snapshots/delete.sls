# SPDX-FileCopyrightText: 2026 Jamal Raza Ansari <asjamalraza@gmail.com>
#
# SPDX-License-Identifier: Apache-2.0

include:
  - util.syncmodules

snapper-delete-snapshots:
  module.run:
    - name: snapshots.delete
    - number: {{ pillar.get('snapshot_number', 0) | yaml_encode }}
    - require:
{%- if grains.get('__suse_reserved_saltutil_states_support', False) %}
      - saltutil: sync_modules
{%- else %}
      - module: sync_modules
{%- endif %}
