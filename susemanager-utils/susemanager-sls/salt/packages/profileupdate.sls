# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: Apache-2.0

packages:
  module.run:
    - name: pkg.info_installed
    - kwargs: {
          attr: 'status,arch,epoch,version,release,install_date_time_t',
{%- if grains.get('__suse_reserved_pkg_all_versions_support', False) %}
          errors: report,
          all_versions: true
{%- else %}
          errors: report
{%- endif %}
      }
{% if grains['os_family'] == 'Suse' %}
products:
  module.run:
    - name: pkg.list_products
{% elif grains['os_family'] == 'RedHat' %}
{% include 'packages/redhatproductinfo.sls' %}
{% if grains['osmajorrelease'] >= 8 %}
modules:
  module.run:
    - name: appstreams.get_enabled_modules
{% endif %}
{% elif grains['os_family'] == 'Debian' %}
debianrelease:
  cmd.run:
    - name: /usr/bin/cat /etc/os-release
    - onlyif: /usr/bin/test -f /etc/os-release
{% endif %}

include:
  - util.syncgrains
  - util.syncstates
  - util.syncmodules
{%- if not pillar.get('imagename') and grains.get('os_family') == 'Suse' and not grains.get('transactional', False) %}
  - snapshots.inventory
{%- endif %}

grains_update:
  module.run:
    - name: grains.items
    - require:
{%- if grains.get('__suse_reserved_saltutil_states_support', False) %}
      - saltutil: sync_grains
{%- else %}
      - module: sync_grains
{%- endif %}

{% if not pillar.get('imagename') %}

status_uptime:
  module.run:
    - name: status.uptime

{%- if not grains.get('transactional', False) %}
reboot_required:
  module.run:
    - name: reboot_info.reboot_required
    {%- if grains['os_family'] == 'RedHat' and grains['osmajorrelease'] < 8 %}
    - onlyif:
      - which needs-restarting
    {%- endif %}
{%- endif %}

kernel_live_version:
  module.run:
    - name: sumautil.get_kernel_live_version
    - require:
{%- if grains.get('__suse_reserved_saltutil_states_support', False) %}
      - saltutil: sync_modules
{%- else %}
      - module: sync_modules
{%- endif %}

{%- if grains.get('transactional', False) %}
package-profile-snapper-list-snapshots:
  cmd.run:
    - name: snapper --json --no-dbus list
{%- endif %}

{% endif %}
