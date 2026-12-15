#!/usr/bin/env bash
# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: GPL-2.0-only

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PLUGIN="${SCRIPT_DIR}/kubectl-mlm_supportconfig"

TMP_ROOT="$(mktemp -d)"
trap 'rm -rf "$TMP_ROOT"' EXIT

MOCK_BIN="${TMP_ROOT}/bin"
mkdir -p "$MOCK_BIN"

cat > "${MOCK_BIN}/kubectl" <<'EOF'
#!/usr/bin/env bash
set -euo pipefail

if [[ -n "${KUBECTL_CALL_LOG:-}" ]]; then
    printf '%s\n' "$*" >> "$KUBECTL_CALL_LOG"
fi

cmd="${1:-}"
shift || true

case "$cmd" in
    get)
        # Collect positional args and -o value
        out_fmt=""
        pos=()
        while [[ $# -gt 0 ]]; do
            case "$1" in
                -n) shift 2 ;;
                -o) out_fmt="${2:-}"; shift 2 ;;
                --sort-by=*) shift ;;
                --ignore-not-found) shift ;;
                *) pos+=("$1"); shift ;;
            esac
        done
        target="${pos[0]:-}"
        pod="${pos[1]:-}"
        if [[ "$target" == "pod" && "$out_fmt" == "jsonpath={.spec.containers[*].name}" ]]; then
            printf '%s\n' "${MOCK_SPEC_CONTAINERS:-app}"
        elif [[ "$target" == "pod" && "$out_fmt" == jsonpath=*initContainerStatuses* ]]; then
            printf '%b' "${MOCK_STATUS_LINES:-}"
        elif [[ "$target" == "pod" && "$out_fmt" == "yaml" ]]; then
            printf 'apiVersion: v1\nkind: Pod\nmetadata:\n  name: %s\n' "$pod"
        elif [[ "$target" == "nodes" && "$out_fmt" == jsonpath=* ]]; then
            printf 'node1\n'
        fi
        ;;
    logs)
        container=""
        all_containers=0
        previous=0
        while [[ $# -gt 0 ]]; do
            case "$1" in
                -n) shift 2 ;;
                -c) container="${2:-}"; shift 2 ;;
                --all-containers) all_containers=1; shift ;;
                --previous) previous=1; shift ;;
                --timestamps|--prefix=true|--tail=*) shift ;;
                *) shift ;;
            esac
        done
        if [[ "$previous" -eq 1 && "$all_containers" -eq 1 ]]; then
            echo 'Error from server (BadRequest): previous terminated container "db-waiter" not found' >&2
            exit 1
        fi
        if [[ "$previous" -eq 1 ]]; then
            if [[ -n "${MOCK_PREV_FAIL_CONTAINERS:-}" ]] && [[ ",${MOCK_PREV_FAIL_CONTAINERS}," == *",${container},"* ]]; then
                echo "Error from server (BadRequest): previous terminated container \"${container}\" not found" >&2
                exit 1
            fi
            printf '2026-12-15T10:00:00Z [pod/test/%s] previous log line for %s\n' "$container" "$container"
        else
            printf '2026-12-15T10:05:00Z [pod/test/app] current log line\n'
        fi
        ;;
    describe|version|top|debug|exec|cp|delete)
        exit 0
        ;;
esac
EOF
chmod +x "${MOCK_BIN}/kubectl"

run_case() {
    local name="$1"
    local pod="$2"
    local spec_containers="$3"
    local status_lines="$4"
    local fail_prev="$5"

    local case_dir="${TMP_ROOT}/${name}"
    mkdir -p "$case_dir"
    local call_log="${case_dir}/kubectl.calls"
    : > "$call_log"

    (
        cd "$case_dir"
        PATH="${MOCK_BIN}:/usr/bin:/bin" \
        KUBECTL_CALL_LOG="$call_log" \
        MOCK_SPEC_CONTAINERS="$spec_containers" \
        MOCK_STATUS_LINES="$status_lines" \
        MOCK_PREV_FAIL_CONTAINERS="$fail_prev" \
        "$PLUGIN" "$pod" "test-ns" >/dev/null 2>&1
    )

    local tarball
    tarball="$(find "$case_dir" -maxdepth 1 -name 'mlm-supportconfig-*.tar.gz' | head -n1)"
    [[ -n "$tarball" ]] || { echo "FAIL [$name]: no tarball created"; exit 1; }

    local extract_dir="${case_dir}/extracted"
    mkdir -p "$extract_dir"
    (cd "$extract_dir" && tar -xzf "$tarball" --strip-components=1)
}

assert_grep() {
    local file="$1"
    local pattern="$2"
    local msg="$3"
    if ! grep -qE "$pattern" "$file"; then
        echo "FAIL: $msg (pattern '$pattern' not found in $file)"
        cat "$file"
        exit 1
    fi
}

# 1. Mixed initContainer (restartCount 0) + container (restartCount 1)
run_case "mixed_restart" "coco-attestation" "coco" 'db-waiter\t0\ncoco\t1\n' ""
summary="${TMP_ROOT}/mixed_restart/extracted/SUMMARY.txt"
prev_log="${TMP_ROOT}/mixed_restart/extracted/pods/coco-attestation/logs-previous.txt"
calls="${TMP_ROOT}/mixed_restart/kubectl.calls"
assert_grep "$summary" '^logs-previous:coco-attestation:[[:space:]]+OK$' "mixed_restart summary should be OK"
[[ -s "$prev_log" ]] || { echo "FAIL [mixed_restart]: logs-previous.txt missing"; exit 1; }
assert_grep "$prev_log" 'previous log line for coco' "mixed_restart should contain coco previous logs"
if grep -qE -- '--all-containers.*--previous|--previous.*--all-containers|-c db-waiter' "$calls"; then
    echo "FAIL [mixed_restart]: should not request --previous for all containers or db-waiter"
    exit 1
fi

# 2. Both initContainer and main container restarted
run_case "multi_restart" "multi-pod" "app" 'init-a\t2\napp\t1\n' ""
summary="${TMP_ROOT}/multi_restart/extracted/SUMMARY.txt"
prev_log="${TMP_ROOT}/multi_restart/extracted/pods/multi-pod/logs-previous.txt"
assert_grep "$summary" '^logs-previous:multi-pod:[[:space:]]+OK$' "multi_restart summary should be OK"
assert_grep "$prev_log" 'previous log line for init-a' "multi_restart should contain init-a previous logs"
assert_grep "$prev_log" 'previous log line for app' "multi_restart should contain app previous logs"

# 3. No restarted containers
run_case "no_restart" "fresh-pod" "app" 'db-waiter\t0\napp\t0\n' ""
summary="${TMP_ROOT}/no_restart/extracted/SUMMARY.txt"
prev_log="${TMP_ROOT}/no_restart/extracted/pods/fresh-pod/logs-previous.txt"
calls="${TMP_ROOT}/no_restart/kubectl.calls"
assert_grep "$summary" '^logs-previous:fresh-pod:[[:space:]]+NONE \(no prior container instance\)$' "no_restart summary should be NONE"
[[ ! -e "$prev_log" ]] || { echo "FAIL [no_restart]: logs-previous.txt should not exist"; exit 1; }
if grep -q -- '--previous' "$calls"; then
    echo "FAIL [no_restart]: --previous should not be called when restartCount is 0"
    exit 1
fi

# 4. Restarted container fails --previous lookup: error text must be preserved
run_case "prev_error" "err-pod" "coco" 'coco\t1\n' "coco"
summary="${TMP_ROOT}/prev_error/extracted/SUMMARY.txt"
prev_log="${TMP_ROOT}/prev_error/extracted/pods/err-pod/logs-previous.txt"
assert_grep "$summary" '^logs-previous:err-pod:[[:space:]]+ERROR \(coco: Error from server \(BadRequest\): previous terminated container "coco" not found\)$' "prev_error should preserve error text"
[[ ! -e "$prev_log" ]] || { echo "FAIL [prev_error]: logs-previous.txt should not exist on total failure"; exit 1; }

# 5. Partial: one restarted container succeeds, one fails
run_case "partial_restart" "partial-pod" "app sidecar" 'app\t1\nsidecar\t1\n' "sidecar"
summary="${TMP_ROOT}/partial_restart/extracted/SUMMARY.txt"
prev_log="${TMP_ROOT}/partial_restart/extracted/pods/partial-pod/logs-previous.txt"
assert_grep "$summary" '^logs-previous:partial-pod:[[:space:]]+PARTIAL \(sidecar: Error from server \(BadRequest\): previous terminated container "sidecar" not found\)$' "partial_restart should record PARTIAL with error"
assert_grep "$prev_log" 'previous log line for app' "partial_restart should keep successful container logs"

echo "All mlm-supportconfig tests passed."
