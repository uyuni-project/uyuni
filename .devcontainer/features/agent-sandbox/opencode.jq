# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: Apache-2.0

# $paths: the globs of secret-paths
($secrets | split("\n") | map(select(. != "" and (startswith("#") | not)))) as $paths |
($ollama | split(",") | map(select(. != ""))) as $ollama_models |
(($providers | split(",") | map(select(. != ""))) +
  (if $ollama_models == [] then [] else ["ollama"] end)) as $allowed |
.providers["amazon-bedrock"].settings.region = $region |
.providers["amazon-bedrock"].models["claude-sonnet"].modelID = $sonnet |
if $ollama_models == [] then . else
  .providers.ollama = {name: "Ollama", package: "@ai-sdk/openai-compatible",
    settings: {baseURL: "http://host.containers.internal:11434/v1"},
    models: ($ollama_models | map({(.): {modelID: ., name: (. + " (Ollama)")}}) | add)} end |
.policies = (if ($allowed | index("*")) then [] else
  [{action: "provider.use", resource: "*", effect: "deny"}] +
  ($allowed | unique | map({action: "provider.use", resource: ., effect: "allow"})) end) |
.permissions += [("read", "edit", "glob", "grep", "list") as $action | $paths[] |
  {action: $action, resource: ., effect: "deny"}] |
.model = (if $model != "" then $model
  elif $ollama_models != [] then "ollama/" + $ollama_models[0] else .model end)
