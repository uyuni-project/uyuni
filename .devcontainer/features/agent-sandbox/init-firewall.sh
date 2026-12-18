#!/bin/bash

# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: Apache-2.0

# Sets up the firewall and the DNS resolver of the sandbox. sandbox-start runs
# it as root when the container starts, with the policy of the container
# configuration (containerEnv in devcontainer.json); the allowlist is the one of
# the Feature plus the files of /etc/agent-sandbox/allowlist.d:
#   SANDBOX_ALLOW_INTERNET  false: only the allowlisted domains; true: the internet
#   SANDBOX_ALLOW_DOMAINS   more domains to allow, separated by commas
#   SANDBOX_HOST_PORTS      ports of the host to allow, separated by commas
#   SANDBOX_ALLOW_NETWORKS  private networks to allow, as CIDRs separated by commas
# In both modes the host, the local and private networks (LAN, VPN, cloud
# metadata), SSH and IPv6 are blocked, and the agents resolve names only
# through dnsmasq, which in allowlist mode answers only for allowed domains.

set -euo pipefail

allow_internet=${SANDBOX_ALLOW_INTERNET:-false}
allow_domains=${SANDBOX_ALLOW_DOMAINS:-}
host_ports=${SANDBOX_HOST_PORTS:-}
allow_networks=${SANDBOX_ALLOW_NETWORKS:-}

error() {
    echo "ERROR: $*" >&2
    exit 1
}
cidr='[0-9]{1,3}(\.[0-9]{1,3}){3}(/[0-9]{1,2})?'
label='[A-Za-z0-9]([A-Za-z0-9-]*[A-Za-z0-9])?'
domain="$label(\.$label)+"
[[ "$allow_internet" =~ ^(true|false)$ ]] ||
    error "SANDBOX_ALLOW_INTERNET must be true or false"
[[ -z "$host_ports" || "$host_ports" =~ ^[0-9]{1,5}(,[0-9]{1,5})*$ ]] ||
    error "SANDBOX_HOST_PORTS must be port numbers separated by commas"
[[ -z "$allow_networks" || "$allow_networks" =~ ^$cidr(,$cidr)*$ ]] ||
    error "SANDBOX_ALLOW_NETWORKS must be IPv4 networks (CIDR) separated by commas"
[[ -z "$allow_domains" || "$allow_domains" =~ ^$domain(,$domain)*$ ]] ||
    error "SANDBOX_ALLOW_DOMAINS must be domain names separated by commas"

dns_port=5353
private_networks="0.0.0.0/8 10.0.0.0/8 100.64.0.0/10 169.254.0.0/16 172.16.0.0/12 192.168.0.0/16 224.0.0.0/4 240.0.0.0/4"

# dnsmasq forwards to the resolvers of /etc/resolv.conf, which Docker or podman
# manage. In allowlist mode it answers only for the allowed domains and their
# subdomains, and adds their addresses to the set the firewall opens: the
# addresses of content delivery networks change, the names do not.
ipset create sandbox-allowed hash:ip -exist
ipset flush sandbox-allowed
{
    echo "port=$dns_port"
    echo "listen-address=127.0.0.1"
    echo "bind-interfaces"
    echo "resolv-file=/etc/resolv.conf"
    echo "cache-size=1000"
    # IPv6 is rejected: no addresses that cannot be reached
    echo "filter-AAAA"
    # SSH to GitHub over port 443
    echo "address=/ssh.github.com/"
    if [ "$allow_internet" = false ]; then
        echo "address=/#/"
        {
            cat /usr/local/share/sandbox/allowlist /etc/agent-sandbox/allowlist.d/* 2>/dev/null |
                grep -v -E '^\s*(#|$)' || true
            tr ',' '\n' <<< "$allow_domains"
            # The AWS sign-in endpoints of the Bedrock profile (prepare-host.sh)
            grep -E "^$domain\$" /var/lib/sandbox/aws-domains 2>/dev/null || true
        } |
            sed '/^$/d' | sort -u | while read -r name; do
                echo "server=/$name/#"
                echo "ipset=/$name/sandbox-allowed"
            done
    fi
} > /run/sandbox/dnsmasq.conf

# Only the filter table and a chain of our own in the nat table change: Docker
# and podman keep rules in the nat table, for example for 127.0.0.11
for table in INPUT OUTPUT FORWARD; do
    iptables -P "$table" ACCEPT
    iptables -F "$table"
done
iptables -t nat -N SANDBOX_DNS 2>/dev/null || iptables -t nat -F SANDBOX_DNS
iptables -t nat -C OUTPUT -j SANDBOX_DNS 2>/dev/null || iptables -t nat -I OUTPUT 1 -j SANDBOX_DNS

# Every DNS query that does not come from dnsmasq (root) goes to dnsmasq,
# whatever resolver it asks
for protocol in udp tcp; do
    iptables -t nat -A SANDBOX_DNS -p "$protocol" --dport 53 -m owner ! --uid-owner 0 \
        -j DNAT --to-destination "127.0.0.1:$dns_port"
done

iptables -A INPUT -i lo -j ACCEPT
iptables -A INPUT -m conntrack --ctstate ESTABLISHED,RELATED -j ACCEPT
iptables -P INPUT DROP
iptables -P FORWARD DROP

reject() { iptables -A OUTPUT "$@" -j REJECT --reject-with icmp-admin-prohibited; }
iptables -A OUTPUT -o lo -j ACCEPT
# The redirected DNS queries: after the redirection, the filter table still
# sees the interface of the original destination
iptables -A OUTPUT -m addrtype --dst-type LOCAL -j ACCEPT
iptables -A OUTPUT -m conntrack --ctstate ESTABLISHED,RELATED -j ACCEPT
for protocol in udp tcp; do
    iptables -A OUTPUT -p "$protocol" --dport 53 -m owner --uid-owner 0 -j ACCEPT
done
# Port 22 is blocked in every mode, before the exceptions below
reject -p tcp --dport 22
# The host, at host.containers.internal: the test database, and the ports
# the user adds
for ip in $(getent ahostsv4 host.containers.internal | awk '{print $1}' | sort -u); do
    for port in ${host_ports//,/ }; do
        iptables -A OUTPUT -d "$ip" -p tcp --dport "$port" -j ACCEPT
    done
done
for network in ${allow_networks//,/ }; do
    iptables -A OUTPUT -d "$network" -j ACCEPT
done
for network in $private_networks; do
    reject -d "$network"
done
if [ "$allow_internet" = true ]; then
    iptables -A OUTPUT -j ACCEPT
else
    iptables -A OUTPUT -m set --match-set sandbox-allowed dst -j ACCEPT
    reject
fi

# IPv6: only loopback
if grep -q . /proc/net/if_inet6 2>/dev/null; then
    for table in INPUT OUTPUT FORWARD; do
        ip6tables -F "$table"
        ip6tables -P "$table" DROP
    done
    ip6tables -A INPUT -i lo -j ACCEPT
    ip6tables -A OUTPUT -o lo -j ACCEPT
    ip6tables -A OUTPUT -j REJECT --reject-with icmp6-adm-prohibited
fi

# The policy applied, for access.sh
printf '%s\n' \
    "SANDBOX_ALLOW_INTERNET=$allow_internet" \
    "SANDBOX_ALLOW_DOMAINS=$allow_domains" \
    "SANDBOX_HOST_PORTS=$host_ports" \
    "SANDBOX_ALLOW_NETWORKS=$allow_networks" > /run/sandbox/policy
echo "Firewall set up: $([ "$allow_internet" = true ] && echo internet || echo allowlist), host ports ${host_ports:-none}"
