# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: Apache-2.0

{% if pillar.get('param_pkgs') %}
pkg_latest:
  pkg.latest:
    -   refresh: true
{%- if grains['os_family'] == 'Debian' %}
    - skip_verify: {{ not pillar.get('mgr_metadata_signing_enabled', false) }}
{%- endif %}
    -   pkgs:
{%- for pkg, arch in pillar.get('param_pkgs', []) %}
    {%- if not arch %}
        - {{ pkg }}
    {%- elif grains['os_family'] == 'Debian' %}
        - {{ pkg }}:{{ arch }}
    {%- else %}
        - {{ pkg }}.{{ arch }}
    {%- endif %}
{%- endfor %}
    -   require:
        - file: mgrchannels*
{% endif %}

include:
  - channels
