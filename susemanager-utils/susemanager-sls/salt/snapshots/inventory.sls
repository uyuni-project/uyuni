# SPDX-FileCopyrightText: 2026 Jamal Raza Ansari <asjamalraza@gmail.com>
#
# SPDX-License-Identifier: Apache-2.0

{%- set btrfs_root = grains.get('kernel') == 'Linux'
                     and 'snapper.list_configs' in salt
                     and salt['mount.active']().get('/', {}).get('fstype') == 'btrfs' %}
{%- set configs = salt['test.try']('snapper.list_configs') if btrfs_root else none %}
{%- set configured = (configs or {}).get('root', {}).get('SUBVOLUME') == '/' %}

{# snapper.list_snapshots omits the active, default and used-space columns. #}
{%- macro inventory(state_id='snapper-list-snapshots', optional=false) %}
{{ state_id }}:
  cmd.run:
    - name: snapper --json --no-dbus list
{%- if optional %}
    # A failed listing must not invalidate a profile update or a completed snapshot operation.
    - success_retcodes: [1]
{%- endif %}
{%- endmacro %}
