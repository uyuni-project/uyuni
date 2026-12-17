#!/usr/bin/env bash
set -euo pipefail
repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../.." && pwd)"
bundle="$repo_root/softwarex-validation/real-120"
state="${1:?Usage: prepare_target.sh STATE_ID RPM_DIRECTORY [--apply]}"
cache="${2:?Usage: prepare_target.sh STATE_ID RPM_DIRECTORY [--apply]}"
mode="${3:---dry-run}"
if [[ "$mode" != '--dry-run' && "$mode" != '--apply' ]]; then
  echo "Invalid mode: $mode" >&2; exit 2
fi
file_list="$(python3 - "$bundle/targets/target-states.json" "$state" <<'PY'
import json,sys
states=json.load(open(sys.argv[1]))['states']
selected=next((x for x in states if x['state_id']==sys.argv[2]),None)
if selected is None:raise SystemExit('Unknown target state: '+sys.argv[2])
for name in selected['rpm_files']:print(name)
PY
)"
mapfile -t filenames <<< "$file_list"
files=()
for filename in "${filenames[@]}"; do
  [[ -f "$cache/$filename" ]] || { echo "Missing RPM: $cache/$filename" >&2; exit 1; }
  files+=("$cache/$filename")
done
if [[ "$mode" == '--apply' ]]; then
  zypper --non-interactive install --oldpackage "${files[@]}"
  rpm -qa --qf '%{NAME} %{EPOCHNUM}:%{VERSION}-%{RELEASE} %{ARCH}\n'
else
  zypper --non-interactive install --dry-run --oldpackage "${files[@]}"
fi
