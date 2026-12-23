# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: Apache-2.0

{% if pillar.get('param_pkgs') %}
pkg_removed:
  pkg.removed:
    -   pkgs:
{%- for pkg, arch, version in pillar.get('param_pkgs', []) %}
    {%- if grains['os_family'] == 'Debian' %}
        - {{ pkg }}:{{ arch }}: {{ version | yaml_encode }}
    {%- elif grains.get('__suse_reserved_pkg_all_versions_support', False) %}
        - {{ pkg }}.{{ arch }}: {{ version | yaml_encode }}
    {%- else %}
        - {{ pkg }}: {{ version | yaml_encode }}
    {%- endif %}
{%- endfor %}
    -   require:
        - file: mgrchannels*
{% endif %}

{% if pillar.get('param_pkgs_duplicates') %}
{% for pkg, arch, version in pillar["param_pkgs_duplicates"] %}
pkg_removed_dup_{{ loop.index0 }}:
  pkg.removed:
    -   pkgs:
    {%- if grains['os_family'] == 'Debian' %}
        - {{ pkg }}:{{ arch }}: {{ version | yaml_encode }}
    {%- elif grains.get('__suse_reserved_pkg_all_versions_support', False) %}
        - {{ pkg }}.{{ arch }}: {{ version | yaml_encode }}
    {%- else %}
        - {{ pkg }}: {{ version | yaml_encode }}
    {%- endif %}
    -   require:
        - file: mgrchannels*

{% endfor %}
{% endif %}

include:
  - channels
