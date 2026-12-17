#!/usr/bin/env bash
set -euo pipefail
repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../.." && pwd)"
bundle="$repo_root/softwarex-validation/real-120"
cache="${1:?Usage: download_selected_rpms.sh CACHE_DIRECTORY}"
mkdir -p "$cache"
python3 - "$bundle/rpms/manifest.json" <<'PY' | while IFS=$'\t' read -r filename url checksum; do
import json,sys
for row in json.load(open(sys.argv[1]))['rpms']:
 print(row['filename']+'\t'+row['url']+'\t'+row['metadata_checksum']['value'])
PY
  curl -fL --retry 3 --output "$cache/$filename" "$url"
  printf '%s  %s\n' "$checksum" "$cache/$filename" | sha512sum --check --status
  printf 'VERIFIED %s\n' "$filename"
done
