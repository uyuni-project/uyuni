#!/bin/bash
# Helper for deploy-to-test-vm: one SSH control socket per test VM.
# Usage: vm.sh <fqdn> open | close | run '<remote command>'
# 'run' passes stdin through to the remote command.
set -euo pipefail

HOST=${1:?usage: vm.sh <fqdn> open|close|run [command]}
ACTION=${2:?usage: vm.sh <fqdn> open|close|run [command]}
KEY=$HOME/.ssh/uyuni-test-vm
# Same socket path as java/scripts/maven/deploy.sh, which re-uses it.
SOCK=$HOME/.ssh/manager-build-tunnel-$HOST-root

case $ACTION in
  open)
    [[ -S $SOCK ]] && exit 0
    # Only the key is used (no password prompt): install it first, see SKILL.md.
    ssh -M -f -N -C -i "$KEY" -o IdentitiesOnly=yes -o BatchMode=yes \
        -o StrictHostKeyChecking=accept-new -o ControlPath="$SOCK" "root@$HOST"
    ;;
  close)
    ssh -O exit -o ControlPath="$SOCK" "root@$HOST"
    ;;
  run)
    ssh -o ControlPath="$SOCK" "root@$HOST" "${3:?missing remote command}"
    ;;
  *)
    echo "unknown action: $ACTION" >&2
    exit 2
    ;;
esac
