<!--
SPDX-FileCopyrightText: 2026 SUSE LLC

SPDX-License-Identifier: GPL-3.0-or-later
-->

# Synchronizing Git sources

Use `spacecmd gitsource_sync` to register Git-backed Ansible playbooks and inventories,
import files into configuration or state channels, and publish custom Salt formulas.
The command uses the API permissions of your spacecmd account and the filesystem
permissions of the account running it. Use repositories you trust to supply playbooks,
inventories, configuration, and Salt code.

Define Git URLs and branches once in the `repositories` object. Each entry in
`sources` selects a consumer and paths relative to the checkout. Use HTTPS or SSH
URLs with Git's normal credential configuration, or absolute `file://` URLs for
local repositories. Git prompts are disabled. Repository trees must use regular
files and directories. Submodules are left uninitialized.

```json
{
  "repositories": {
    "infra": {
      "url": "https://git.example.com/ops/infra.git",
      "branch": "main"
    }
  },
  "sources": [
    {
      "repository": "infra",
      "type": "ansible-playbook",
      "control_node_id": 1000010000,
      "path": "ansible/playbooks",
      "autosync": true
    },
    {
      "repository": "infra",
      "type": "ansible-inventory",
      "control_node_id": 1000010000,
      "path": "ansible/inventory/production",
      "autosync": true
    }
  ]
}
```

Run an Ansible manifest **on the control node** identified by `control_node_id`.
The Salt minion on that node needs read access to the cache. When the configured
branch advances, the command updates the existing Ansible registration to a new
checkout. An inventory path change uses Uyuni's existing refresh mechanism. Old
checkouts are retained for already scheduled actions that reference them. If a
source path is renamed in the manifest, remove its previous registration through
the Ansible control node page when it is no longer needed.

The following entries can use the same repository definition in a separate manifest
run on the **Uyuni server**. For a containerized server, run it inside the server
container so the formula paths are available.

```json
[
  {
    "repository": "infra",
    "type": "configuration",
    "channel": "web-config",
    "environment": "production",
    "files": {
      "/etc/motd": "config/motd",
      "/etc/web.conf": {"path": "config/web.conf", "mode": "0640", "group": "web"}
    },
    "hosts": ["web01.example.com"],
    "groups": ["Web servers"]
  },
  {
    "repository": "infra",
    "type": "configuration",
    "channel": "web-state",
    "environment": "production",
    "channel_type": "state",
    "files": {"/init.sls": "states/web/init.sls"}
  },
  {
    "repository": "infra",
    "type": "salt-formula",
    "formula": "my-web",
    "states_path": "formulas/my-web/states",
    "metadata_path": "formulas/my-web/metadata"
  }
]
```

The environment prefixes the configuration channel label, for example
`production-web-config`. Use system names or IDs for `hosts`, and Uyuni system
group names for `groups`. File definitions can specify `owner`, `group` and
`mode`. The defaults are root ownership and mode 0644, or 0755 for an executable
Git file. State channel `/init.sls` is managed through the state channel API.
Repeated runs update changed files and add missing subscriptions. Files and
subscriptions removed from the manifest remain managed through Uyuni.

Formula names must be unique. The formula needs an `init.sls` in its states
directory and a `form.yml` in its metadata directory. The command publishes the
states and metadata via versioned directories under `/srv/salt` and
`/srv/formula_metadata`. Assign the formula through the normal Uyuni workflow.

Run a sync manually, including sources with autosync disabled.

```sh
spacecmd -c /etc/spacecmd/git-sync.conf -- gitsource_sync /etc/uyuni/git-sources.json
```

To poll Git automatically, run the following command on your preferred schedule,
for example from cron. It selects entries with `"autosync": true`. Keep the
manifest, spacecmd credentials and cache accessible to the scheduled account.

```sh
spacecmd -c /etc/spacecmd/git-sync.conf -- gitsource_sync /etc/uyuni/git-sources.json --scheduled
```

Install Git on each host running the command. Use `--cache-dir` to select a
persistent checkout directory. The default is `~/.cache/uyuni/git-sources`.
A failed fetch leaves the previous checkout in place. Fix a reported error and
run the command again to retry.
