#!/usr/bin/env bash
set -euo pipefail
repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../.." && pwd)"
bundle="$repo_root/softwarex-validation/real-120"
cache="${1:?Usage: check_selected_rpms.sh RPM_DIRECTORY}"
mapfile -t filenames < <(python3 - "$bundle/rpms/manifest.json" <<'PY'
import json,sys
for row in json.load(open(sys.argv[1]))['rpms']:print(row['filename'])
PY
)
files=()
for filename in "${filenames[@]}"; do
  [[ -f "$cache/$filename" ]] || { echo "Missing RPM: $filename" >&2; exit 1; }
  zypper --non-interactive install --dry-run --oldpackage --no-recommends "$cache/$filename" >/dev/null
  printf '%s\t0\n' "$filename"
  files+=("$cache/$filename")
done
zypper --non-interactive install --dry-run --oldpackage --no-recommends "${files[@]}" >/dev/null
printf 'COMBINED\t0\n'
