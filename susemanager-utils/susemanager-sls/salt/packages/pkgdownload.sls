# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: Apache-2.0

{% if pillar.get('param_pkgs') %}
pkg_downloaded:
  pkg.downloaded:
    - pkgs:
{%- for pkg, arch, version in pillar.get('param_pkgs', []) %}
    {%- if grains['os_family'] == 'Debian' and arch %}
        {%- set name = pkg ~ ':' ~ arch %}
    {%- elif arch and (not version or grains.get('__suse_reserved_pkg_all_versions_support', False)) %}
        {%- set name = pkg ~ '.' ~ arch %}
    {%- else %}
        {%- set name = pkg %}
    {%- endif %}
    {%- if version %}
        - {{ name }}: {{ version }}
    {%- else %}
        - {{ name }}
    {%- endif %}
{%- endfor %}
    - require:
        - file: mgrchannels*
{% endif %}

include:
  - channels
