<!--
SPDX-FileCopyrightText: 2026 SUSE LLC

SPDX-License-Identifier: Apache-2.0
-->

## Uyuni

- For Java tests, follow the `run-java-tests` skill: the user starts the test
  database on the host, and the sandbox reaches it at
  `host.containers.internal:5432`.
- `wlc` works only if the user gave a Weblate key. Never read, print or ask
  for it; without it, hand over the commands.
- Clone the documentation under `~/src`:
  `https://github.com/uyuni-project/uyuni-docs`. `SUSE/spacewalk` is private
  and cannot be reached.
