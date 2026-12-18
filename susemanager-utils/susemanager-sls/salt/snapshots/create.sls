# SPDX-FileCopyrightText: 2026 Jamal Raza Ansari <asjamalraza@gmail.com>
#
# SPDX-License-Identifier: Apache-2.0

include:
  - util.syncmodules

snapper-create-snapshot:
  module.run:
    - name: snapshots.create
    - description: {{ pillar.get('snapshot_description', '') | yaml_dquote }}
    - require:
{%- if grains.get('__suse_reserved_saltutil_states_support', False) %}
      - saltutil: sync_modules
{%- else %}
      - module: sync_modules
{%- endif %}
