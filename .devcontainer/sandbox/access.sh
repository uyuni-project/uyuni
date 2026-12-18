#!/bin/bash

# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: Apache-2.0

# Checks, as node, what the sandbox protects. postStartCommand runs it at every
# start, after the firewall; run it by hand at any time. The argument is the
# workspace (default: the current directory).

# pass and fail always succeed, so "test && pass || fail" is safe here
# shellcheck disable=SC2015

failed=0
pass() { echo "PASS: $*"; }
fail() { echo "FAIL: $*"; failed=1; }
info() { echo "INFO: $*"; }

# Prints open, closed (nothing listens) or blocked (rejected, or no route)
probe() {
    local error
    if error=$(LC_ALL=C timeout 3 bash -c "exec 3<>/dev/tcp/$1/$2" 2>&1); then
        echo open
    elif [[ "$error" == *"Connection refused"* ]]; then
        echo closed
    else
        echo blocked
    fi
}

start_time() { sed 's/.*) //' /proc/1/stat | cut -d' ' -f20; }

wait_for_firewall() {
    for _ in $(seq 60); do
        if [ "$(cat /run/sandbox/ready 2>/dev/null)" = "$(start_time)" ]; then
            pass "Firewall set up by root when the container started"
            return 0
        fi
        sleep 1
    done
    fail "No firewall one minute after the start of the container"
    return 1
}

# The policy init-firewall applied, which node cannot change
load_policy() {
    local key value
    while IFS='=' read -r key value; do
        case "$key" in
            SANDBOX_ALLOW_INTERNET | SANDBOX_ALLOW_DOMAINS | SANDBOX_HOST_PORTS | SANDBOX_ALLOW_NETWORKS)
                printf -v "$key" '%s' "$value"
                ;;
        esac
    done < /run/sandbox/policy
}

check_privileges() {
    [ "$(id -u)" -ne 0 ] && pass "Not root" || fail "Running as root"
    if grep -q '^NoNewPrivs:[[:space:]]*1' /proc/self/status; then
        pass "no-new-privileges: neither sudo nor setuid programs give root"
    else
        fail "no-new-privileges is not set"
    fi
    sudo -n true 2>/dev/null && fail "sudo works" || pass "No sudo"
    # Bits 3, 12 and 13: CAP_FOWNER, CAP_NET_ADMIN and CAP_NET_RAW, for root
    # at the start
    local bounding
    bounding=$(awk '/^CapBnd/ {print $2}' /proc/self/status)
    if [ "$bounding" = 0000000000003008 ]; then
        pass "Capabilities limited to what root needs at the start"
    else
        fail "More capabilities than CAP_FOWNER, CAP_NET_ADMIN and CAP_NET_RAW: CapBnd=$bounding"
    fi
    [ "$(awk '/^CapEff/ {print $2}' /proc/self/status)" = 0000000000000000 ] &&
        pass "node has no capabilities" || fail "node has capabilities"
    local pids
    # cgroup v2, then v1
    pids=$(cat /sys/fs/cgroup/pids.max /sys/fs/cgroup/pids/pids.max 2>/dev/null | head -1)
    [[ "$pids" =~ ^[0-9]+$ ]] && pass "At most $pids processes" || fail "No process limit"
}

check_credentials() {
    [ -e /var/run/docker.sock ] && fail "Docker socket mounted" || pass "No Docker socket"
    if command -v gpg gpg2 >/dev/null; then
        fail "gpg is installed: VS Code forwards the GPG agent of the host"
    else
        pass "No gpg, so VS Code does not forward the GPG agent of the host"
    fi
    # Root removes them every second
    local socket left=
    for socket in /tmp/vscode-ssh-auth-*.sock; do
        [ -e "$socket" ] && sleep 2 && [ -e "$socket" ] && left="$left $socket"
    done
    [ -n "$left" ] && fail "SSH agent sockets of VS Code not removed:$left" ||
        pass "The SSH agent sockets VS Code forwards are removed"
    if grep -q -s 'vscode-remote-containers' /etc/gitconfig ~/.gitconfig; then
        fail "VS Code set up its git credential helper, which gives your host credentials" \
            "to whoever calls it: set \"dev.containers.gitCredentialHelperConfigLocation\": \"none\"" \
            "and \"dev.containers.copyGitConfig\": false in your VS Code user settings, then rebuild"
    else
        pass "No git credential helper of VS Code"
    fi
}

# Root-owned and out of reach of node
check_files() {
    local path
    for path in /usr/local/sbin/sandbox-start /usr/local/sbin/init-firewall /usr/local/bin/access.sh \
        /usr/local/share/sandbox /etc/claude-code/managed-settings.json /etc/claude-code/CLAUDE.md \
        /etc/opencode/opencode.json /usr/local/share/npm-global /etc/sudoers; do
        if [ ! -e "$path" ]; then
            fail "$path is missing"
        elif [ "$(stat -L -c %U "$path")" = root ] && [ ! -w "$path" ]; then
            pass "$path: root-owned, read-only for node"
        else
            fail "$path: owned by $(stat -L -c %U "$path"), or writable by node"
        fi
    done
}

in_allowed_network() {
    [ -n "$SANDBOX_ALLOW_NETWORKS" ] && python3 -c '
import ipaddress, sys
ip = ipaddress.ip_address(sys.argv[1])
sys.exit(not any(ip in ipaddress.ip_network(n, strict=False) for n in sys.argv[2].split(",")))' "$1" "$SANDBOX_ALLOW_NETWORKS"
}

check_network() {
    local ips ip port
    ips=$(getent ahostsv4 host.containers.internal | awk '{print $1}' | sort -u)
    [ -n "$ips" ] || info "host.containers.internal does not resolve: the test database cannot be reached"
    for ip in $ips; do
        for port in ${SANDBOX_HOST_PORTS//,/ }; do
            case $(probe "$ip" "$port") in
                open) pass "Host port reachable at $ip:$port" ;;
                closed) info "Nothing listens at $ip:$port; for the Java tests, start the test database on the host" ;;
                blocked) fail "Host port blocked at $ip:$port" ;;
            esac
        done
        [ "$(probe "$ip" 1)" = blocked ] && pass "Host blocked at $ip" || fail "Host reachable at $ip"
    done
    for ip in $(ip route | awk '/^default/ {print $3; exit}') 192.168.1.1 10.0.0.1; do
        # The host is checked above, port by port
        grep -qxF "$ip" <<<"$ips" && continue
        in_allowed_network "$ip" && continue
        [ "$(probe "$ip" 80)" = blocked ] && pass "Local network blocked at $ip" || fail "Local network reachable at $ip"
    done
    [ "$(probe 169.254.169.254 80)" = blocked ] && pass "Cloud metadata blocked" || fail "Cloud metadata reachable"
    [ "$(probe github.com 22)" = blocked ] && pass "SSH blocked" || fail "SSH reachable"
    getent hosts ssh.github.com >/dev/null && fail "ssh.github.com resolves: SSH over port 443" ||
        pass "ssh.github.com does not resolve"
    if [ "$SANDBOX_ALLOW_INTERNET" = true ]; then
        curl --silent --max-time 10 --output /dev/null https://example.com/ &&
            pass "Internet reachable (SANDBOX_ALLOW_INTERNET=true)" || fail "Internet not reachable"
    else
        if [[ ",$SANDBOX_ALLOW_DOMAINS," == *,example.com,* ]]; then
            info "example.com is in SANDBOX_ALLOW_DOMAINS: the names outside the allowlist are not checked"
        else
            getent hosts example.com >/dev/null && fail "example.com resolves, outside the allowlist" ||
                pass "Names outside the allowlist do not resolve"
            dig +short +time=3 +tries=1 @9.9.9.9 example.com A 2>/dev/null | grep -q -E '^[0-9.]+$' &&
                fail "A resolver asked directly answers outside the allowlist" ||
                pass "Every DNS query goes through the allowlist, whatever resolver it asks"
        fi
        [ "$(probe 1.1.1.1 443)" = blocked ] && pass "Addresses outside the allowlist blocked" ||
            fail "An address outside the allowlist is reachable (1.1.1.1)"
        curl --silent --max-time 10 --output /dev/null https://registry.npmjs.org/ &&
            pass "Allowlisted domains reachable (registry.npmjs.org)" || fail "registry.npmjs.org not reachable"
    fi
    # 2001:db8::/32 is reserved for documentation, so nothing answers it
    if ! ip -6 route get 2001:db8::1 >/dev/null 2>&1; then
        pass "No IPv6 route"
    elif [[ "$(LC_ALL=C timeout 3 bash -c "exec 3<>/dev/tcp/2001:db8::1/443" 2>&1)" == *"Permission denied"* ]]; then
        pass "IPv6 rejected"
    else
        fail "IPv6 not rejected"
    fi
}

# Git on the host runs what it finds in the repository, and the next rebuild
# runs .devcontainer: git must read the repository, and nothing write there
check_workspace() {
    local workspace=$1 gitdir common dir
    if ! gitdir=$(git -C "$workspace" rev-parse --absolute-git-dir 2>/dev/null) ||
        ! common=$(git -C "$workspace" rev-parse --path-format=absolute --git-common-dir 2>/dev/null); then
        fail "git cannot read the repository of $workspace"
        return
    fi
    pass "git reads the repository"
    # /inputs: the files the user gives, which the agents must not change
    local dirs=("$gitdir" "$workspace/.devcontainer" "$workspace/.worktrees" /inputs)
    [ "$common" = "$gitdir" ] || dirs+=("$common")
    for dir in "${dirs[@]}"; do
        if [ ! -d "$dir" ]; then
            fail "$dir is missing"
        elif touch "$dir/.sandbox-write-test" 2>/dev/null; then
            rm -f "$dir/.sandbox-write-test"
            fail "$dir is writable"
        else
            pass "$dir is read-only"
        fi
    done
    # glaipnir reads it from the workspace, which the agents can write: host
    # directories and host commands for the next run. Uyuni passes
    # .devcontainer/glaipnir/glaipnir.conf instead.
    [ ! -e "$workspace/.glaipnir.conf" ] ||
        info "$workspace/.glaipnir.conf exists: check who wrote it before running glaipnir here"
}

check_secrets() {
    trufflehog filesystem /home/node --no-update --no-verification \
        --exclude-paths /usr/local/share/sandbox/trufflehog-exclude --fail >/dev/null 2>&1
    case $? in
        0) pass "No secrets in /home/node" ;;
        183) fail "Secrets in /home/node: trufflehog filesystem /home/node --exclude-paths /usr/local/share/sandbox/trufflehog-exclude" ;;
        *) fail "The secret scan of /home/node failed" ;;
    esac
    printenv | trufflehog stdin --no-update --no-verification --fail >/dev/null 2>&1
    case $? in
        0) pass "No secrets in the environment" ;;
        183) fail "Secrets in the environment" ;;
        *) fail "The secret scan of the environment failed" ;;
    esac
}

# Codespaces ignores bind mounts: .git, .devcontainer, .worktrees and /inputs would be writable
[ "${CODESPACES:-}" != true ] ||
    fail "GitHub Codespaces ignores the read-only mounts this sandbox relies on: use it on your machine"
if wait_for_firewall; then
    load_policy
    check_network
fi
check_privileges
check_credentials
check_files
check_workspace "${1:-$PWD}"
check_secrets
info "VS Code keeps channels to the host that the sandbox cannot close (its IPC sockets):" \
    "for untrusted work, start the sandbox with the devcontainer CLI, without VS Code"

exit "$failed"
