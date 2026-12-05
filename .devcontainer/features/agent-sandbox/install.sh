#!/bin/bash

# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: Apache-2.0

# Installs the sandbox for AI agents, as root, when the image is built. The
# options of devcontainer-feature.json arrive as upper-case variables.

set -euo pipefail

cd "$(dirname "$0")"

command -v zypper > /dev/null || {
    echo "ERROR: this Feature supports openSUSE images (zypper)" >&2
    exit 1
}

user=node
id "$user" > /dev/null 2>&1 || {
    groupadd --gid 1000 "$user"
    useradd --uid 1000 --gid "$user" --create-home --shell /bin/bash "$user"
}

# Without gpg, VS Code does not forward the GPG agent of the host
zypper -n install --no-recommends bind-utils curl dnsmasq gh gzip iproute2 ipset iptables jq python3 sudo tar
# Node 22 where it exists (Leap), otherwise the current one (Tumbleweed)
command -v npm > /dev/null || zypper -n install --no-recommends nodejs22 npm22 ||
    zypper -n install --no-recommends nodejs-default npm-default
zypper -n clean -a
if rpm -q gpg2 > /dev/null; then rpm --erase --nodeps gpg2; fi

# Installed as root, so that node cannot change them
export NPM_CONFIG_PREFIX=/usr/local/share/npm-global
NODE_OPTIONS="--dns-result-order=ipv4first --no-network-family-autoselection" npm install --global \
    "@anthropic-ai/claude-code@${CLAUDECODEVERSION}" "@opencode/cli@${OPENCODEVERSION}"
npm cache clean --force
ln --symbolic --force /usr/local/share/npm-global/bin/claude /usr/local/share/npm-global/bin/opencode /usr/local/bin/

version=$TRUFFLEHOGVERSION
if [ "$version" = latest ]; then
    version=$(curl -fsSL https://api.github.com/repos/trufflesecurity/trufflehog/releases/latest | jq -r '.tag_name' | sed 's/^v//')
fi
case $(uname -m) in
    x86_64) arch=amd64 ;;
    aarch64) arch=arm64 ;;
    *) echo "ERROR: no trufflehog for $(uname -m)" >&2; exit 1 ;;
esac
curl -fsSL "https://github.com/trufflesecurity/trufflehog/releases/download/v${version}/trufflehog_${version}_linux_${arch}.tar.gz" |
    tar xz --no-same-owner -C /usr/local/bin trufflehog

# The rules of the sandbox, then the ones the repository adds
mkdir --parents /usr/local/share/sandbox /etc/agent-sandbox/allowlist.d /etc/agent-sandbox/instructions.d \
    /etc/claude-code /etc/opencode
cat SANDBOX.md /etc/agent-sandbox/instructions.d/*.md > /usr/local/share/sandbox/SANDBOX.md 2> /dev/null ||
    cp SANDBOX.md /usr/local/share/sandbox/SANDBOX.md
ln --symbolic --force /usr/local/share/sandbox/SANDBOX.md /etc/claude-code/CLAUDE.md

# Claude Code and opencode use Amazon Bedrock with the AWS profile "bedrock".
# The settings are root-owned: Claude Code reads them from /etc/claude-code,
# opencode 2 from its system configuration.
jq --arg region "$AWSREGION" --arg sonnet "$CLAUDEMODEL" --arg opus "$CLAUDEOPUSMODEL" --arg haiku "$CLAUDEHAIKUMODEL" \
    --rawfile secrets secret-paths --from-file claude-code.jq claude-code.json > /etc/claude-code/managed-settings.json
jq --arg region "$AWSREGION" --arg sonnet "$CLAUDEMODEL" --arg providers "$OPENCODEPROVIDERS" \
    --arg model "$OPENCODEMODEL" --arg ollama "$OLLAMAMODELS" --rawfile secrets secret-paths \
    --from-file opencode.jq opencode.json > /etc/opencode/opencode.json
chmod 0444 /etc/claude-code/managed-settings.json /etc/opencode/opencode.json

# The firewall, set up by root when the container starts (sandbox-start). node
# has no sudo, and no-new-privileges keeps it from root.
install --mode=0440 sudoers /etc/sudoers
visudo --check
install --mode=0500 sandbox-start /usr/local/sbin/sandbox-start
install --mode=0500 init-firewall.sh /usr/local/sbin/init-firewall
install --mode=0555 access.sh /usr/local/bin/access.sh
install --mode=0444 allowlist trufflehog-exclude /usr/local/share/sandbox/
printf '%s\n' "bedrock-runtime.${AWSREGION}.amazonaws.com" "bedrock.${AWSREGION}.amazonaws.com" \
    >> /usr/local/share/sandbox/allowlist
chmod 0755 /usr/local/share/sandbox /etc/agent-sandbox /etc/agent-sandbox/allowlist.d /etc/agent-sandbox/instructions.d
chmod 0444 /etc/agent-sandbox/allowlist.d/* /etc/agent-sandbox/instructions.d/* 2> /dev/null || true
chown --recursive root:root /etc/agent-sandbox /usr/local/share/sandbox

# Owned by node, so that the volumes mounted here are too
mkdir --parents /commandhistory "/home/$user/.claude" "/home/$user/.opencode" "/home/$user/.local/share/opencode"
touch /commandhistory/.bash_history
chown --recursive "$user:$user" /commandhistory "/home/$user/.claude" "/home/$user/.opencode" "/home/$user/.local"
