# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: GPL-3.0-or-later

"""Tests for Git-backed sources."""

import subprocess
from unittest.mock import Mock

import pytest

from spacecmd import gitsource


def git(repository, *args):
    """Run Git commands against the local test repository."""
    subprocess.run(
        ["git", "-C", str(repository), *args], check=True, capture_output=True
    )


@pytest.fixture(name="repository")
def git_repository(tmp_path):
    """Build a real repository containing all supported source layouts."""
    directory = tmp_path / "origin"
    directory.mkdir()
    git(directory, "init", "-q", "-b", "main")
    git(directory, "config", "user.name", "Uyuni tests")
    git(directory, "config", "user.email", "tests@example.test")
    for path, content in {
        "playbooks/site.yml": "---\n- hosts: all\n",
        "inventory/hosts.ini": "[test]\nminion.example.test\n",
        "config/motd": "From Git\n",
        "states/init.sls": "inspect: test.nop\n",
        "metadata/form.yml": "test: {}\n",
    }.items():
        file_path = directory / path
        file_path.parent.mkdir(parents=True, exist_ok=True)
        file_path.write_text(content, encoding="utf-8")
    git(directory, "add", ".")
    git(directory, "commit", "-qm", "First version")
    return directory


def settings(repository, sources):
    """Build a sync manifest pointing at the fixture repository."""
    return {
        "repositories": {"infra": {"url": repository.as_uri(), "branch": "main"}},
        "sources": [{"repository": "infra", **source} for source in sources],
    }


def api():
    """Mock the existing XML-RPC integration endpoints."""
    client = Mock()
    client.ansible.listAnsiblePaths.return_value = []
    client.configchannel.listGlobals.return_value = []
    client.configchannel.listFiles.return_value = []
    client.configchannel.lookupFileInfo.return_value = []
    client.system.config.listChannels.return_value = []
    client.systemgroup.listAssignedConfigChannels.return_value = []
    return client


def test_registers_playbook_and_inventory_from_one_git_checkout(tmp_path, repository):
    config = settings(
        repository,
        [
            {"type": "ansible-playbook", "path": "playbooks", "control_node_id": 21},
            {
                "type": "ansible-inventory",
                "path": "inventory/hosts.ini",
                "control_node_id": 21,
            },
        ],
    )
    client = api()
    assert gitsource.sync_sources(client, "session", config, tmp_path / "cache") == 0
    sources = [call.args[1] for call in client.ansible.createAnsiblePath.call_args_list]
    assert [source["type"] for source in sources] == ["playbook", "inventory"]
    assert [item["server_id"] for item in sources] == [21, 21]
    assert len(list((tmp_path / "cache" / "infra").iterdir())) == 1


def test_scheduled_sync_updates_the_registered_inventory(tmp_path, repository):
    config = settings(
        repository,
        [
            {"type": "ansible-playbook", "path": "playbooks", "control_node_id": 21},
            {
                "type": "ansible-inventory",
                "path": "inventory/hosts.ini",
                "control_node_id": 21,
                "autosync": True,
            },
        ],
    )
    client = api()
    cache = tmp_path / "cache"
    assert gitsource.sync_sources(client, "session", config, cache, scheduled=True) == 0
    old_path = client.ansible.createAnsiblePath.call_args.args[1]["path"]
    client.ansible.listAnsiblePaths.return_value = [
        {"type": "inventory", "id": 13, "path": old_path}
    ]
    client.ansible.createAnsiblePath.reset_mock()
    (repository / "inventory/hosts.ini").write_text(
        "second.example.test\n", encoding="utf-8"
    )
    git(repository, "commit", "-qam", "Change inventory")
    assert gitsource.sync_sources(client, "session", config, cache, scheduled=True) == 0

    client.ansible.createAnsiblePath.assert_not_called()
    args = client.ansible.updateAnsiblePath.call_args.args
    assert args[:2] == ("session", 13)
    assert args[2]["path"] != old_path
    assert (tmp_path / old_path).read_text(encoding="utf-8").startswith("[test]")
    assert (tmp_path / args[2]["path"]).read_text(
        encoding="utf-8"
    ) == "second.example.test\n"


def test_configuration_uses_environment_and_subscribes_hosts_and_groups(
    tmp_path, repository
):
    config = settings(
        repository,
        [
            {
                "type": "configuration",
                "channel": "config",
                "environment": "prod",
                "files": {"/etc/motd": {"path": "config/motd", "mode": "0600"}},
                "hosts": ["minion.example.test"],
                "groups": ["Web"],
            }
        ],
    )
    client = api()
    client.system.listSystems.return_value = [
        {"id": 123, "name": "minion.example.test"}
    ]
    assert gitsource.sync_sources(client, "session", config, tmp_path / "cache") == 0
    client.configchannel.create.assert_called_once_with(
        "session", "prod-config", "prod-config", "Managed from a Git source", "normal"
    )
    client.configchannel.createOrUpdatePath.assert_called_once_with(
        "session",
        "prod-config",
        "/etc/motd",
        False,
        {
            "contents": "RnJvbSBHaXQK",
            "contents_enc64": True,
            "binary": False,
            "owner": "root",
            "group": "root",
            "permissions": "600",
        },
    )
    client.system.config.addChannels.assert_called_once_with(
        "session", [123], ["prod-config"], False
    )
    client.systemgroup.subscribeConfigChannel.assert_called_once_with(
        "session", "Web", ["prod-config"]
    )


def test_state_channel_skips_unchanged_files_and_subscriptions(tmp_path, repository):
    config = settings(
        repository,
        [
            {
                "type": "configuration",
                "channel": "states",
                "channel_type": "state",
                "files": {"/init.sls": "states/init.sls"},
                "hosts": [123],
                "groups": ["Web"],
            }
        ],
    )
    client = api()
    client.configchannel.listGlobals.return_value = [{"label": "states"}]
    client.configchannel.getDetails.return_value = {
        "configChannelType": {"label": "state"}
    }
    client.configchannel.listFiles.return_value = [{"path": "/init.sls"}]
    client.configchannel.lookupFileInfo.return_value = [
        {"path": "/init.sls", "type": "sls", "contents": "inspect: test.nop\n"}
    ]
    client.system.config.listChannels.return_value = [{"label": "states"}]
    client.systemgroup.listAssignedConfigChannels.return_value = [{"label": "states"}]
    assert gitsource.sync_sources(client, "session", config, tmp_path / "cache") == 0
    client.configchannel.updateInitSls.assert_not_called()
    client.system.config.addChannels.assert_not_called()
    client.systemgroup.subscribeConfigChannel.assert_not_called()

    (repository / "states/init.sls").write_text("changed: test.nop\n", encoding="utf-8")
    git(repository, "commit", "-qam", "Change state")
    assert gitsource.sync_sources(client, "session", config, tmp_path / "cache") == 0
    client.configchannel.updateInitSls.assert_called_once_with(
        "session",
        "states",
        {"contents": "Y2hhbmdlZDogdGVzdC5ub3AK", "contents_enc64": True},
    )


def test_publishes_formula_and_reuses_existing_version(
    tmp_path, monkeypatch, repository
):
    salt, metadata = tmp_path / "salt", tmp_path / "formula_metadata"
    monkeypatch.setattr(gitsource, "_FORMULA_ROOTS", (salt, metadata))
    manifest = settings(
        repository,
        [
            {
                "type": "salt-formula",
                "formula": "example",
                "states_path": "states",
                "metadata_path": "metadata",
            }
        ],
    )
    client = api()
    cache = tmp_path / "cache"
    assert gitsource.sync_sources(client, "session", manifest, cache) == 0
    version = (salt / "example").resolve()
    assert (version / "init.sls").is_file()
    assert version.stat().st_mode & 0o777 == 0o755
    assert (version / "init.sls").stat().st_mode & 0o777 == 0o644
    assert (metadata / "example" / "form.yml").is_file()
    assert gitsource.sync_sources(client, "session", manifest, cache) == 0
    assert (salt / "example").resolve() == version

    (repository / "states/init.sls").write_text("updated: test.nop\n", encoding="utf-8")
    git(repository, "commit", "-qam", "Update formula")
    assert gitsource.sync_sources(client, "session", manifest, cache) == 0
    assert (salt / "example" / "init.sls").read_text(
        encoding="utf-8"
    ) == "updated: test.nop\n"
    assert (version / "init.sls").read_text(encoding="utf-8") == "inspect: test.nop\n"


def test_failed_checkout_keeps_the_previous_ansible_path(tmp_path, repository):
    config = settings(
        repository,
        [
            {
                "type": "ansible-inventory",
                "path": "inventory/hosts.ini",
                "control_node_id": 21,
            }
        ],
    )
    client = api()
    cache = tmp_path / "cache"
    assert gitsource.sync_sources(client, "session", config, cache) == 0
    previous = client.ansible.createAnsiblePath.call_args.args[1]["path"]
    (repository / "unsafe").symlink_to("/etc")
    git(repository, "add", "unsafe")
    git(repository, "commit", "-qm", "Add symlink")
    assert gitsource.sync_sources(client, "session", config, cache) == 1
    assert (tmp_path / previous).is_file()
    client.ansible.updateAnsiblePath.assert_not_called()
