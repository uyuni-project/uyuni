# SPDX-FileCopyrightText: 2026 Jamal Raza Ansari <asjamalraza@gmail.com>
#
# SPDX-License-Identifier: Apache-2.0

"""Render the snapshot states with the minion's Salt functions."""

import json
from pathlib import Path
from unittest.mock import Mock

import pytest
import yaml
from jinja2 import Environment, FileSystemLoader

SALT_STATES = Path(__file__).resolve().parents[2] / "salt"
INVENTORY = "snapper-list-snapshots"
PROFILE_INVENTORY = "package-profile-snapper-list-snapshots"


@pytest.fixture(name="salt")
def salt_functions():
    """A Btrfs minion with a root config and one saved snapshot."""
    functions = {
        "mount.active": Mock(return_value={"/": {"fstype": "btrfs"}}),
        "snapper.list_configs": Mock(return_value={"root": {"SUBVOLUME": "/"}}),
        "snapper.list_snapshots": Mock(return_value=[{"id": 0}, {"id": 3}]),
    }
    functions["test.try"] = lambda module: functions[module]()
    return functions


def render(state, salt, pillar=None, **grains):
    """Use a JSON string literal for Salt's double-quoted YAML scalar."""
    env = Environment(loader=FileSystemLoader(str(SALT_STATES)))
    env.filters["yaml_dquote"] = lambda text: json.dumps(text, ensure_ascii=False)
    template = env.get_template(state + ".sls")
    return yaml.safe_load(
        template.render(
            salt=salt,
            grains={"kernel": "Linux", "os_family": "Suse", **grains},
            pillar=pillar or {},
        )
    )


@pytest.mark.parametrize(
    "os_family, transactional", [("Suse", True), ("Suse", False), ("Debian", False)]
)
def test_profile_and_refresh_share_inventory(salt, os_family, transactional):
    grains = {"os_family": os_family, "transactional": transactional}
    profile = render("packages/profileupdate", salt, **grains)
    refresh = render("snapshots/refresh", salt, **grains)
    command = {"name": "snapper --json --no-dbus list"}
    assert command in profile[PROFILE_INVENTORY]["cmd.run"]
    assert {"success_retcodes": [1]} in profile[PROFILE_INVENTORY]["cmd.run"]
    assert refresh[INVENTORY]["cmd.run"] == [command]


def test_profile_skips_image_builds(salt):
    profile = render("packages/profileupdate", salt, {"imagename": "image"})
    assert PROFILE_INVENTORY not in profile
    salt["snapper.list_configs"].assert_not_called()


def test_profile_without_snapper(salt):
    del salt["snapper.list_configs"]
    assert PROFILE_INVENTORY not in render("packages/profileupdate", salt)


def test_profile_skips_other_filesystems(salt):
    salt["mount.active"].return_value = {"/": {"fstype": "ext4"}}
    assert PROFILE_INVENTORY not in render("packages/profileupdate", salt)
    salt["snapper.list_configs"].assert_not_called()


@pytest.mark.parametrize("configs", [None, {}, {"root": {"SUBVOLUME": "/home"}}])
def test_missing_root_config_only_blocks_snapshot_actions(salt, configs):
    salt["snapper.list_configs"].return_value = configs
    assert PROFILE_INVENTORY not in render("packages/profileupdate", salt)
    for operation in ("refresh", "create", "delete"):
        state = render("snapshots/" + operation, salt, {"snapshot_number": 3})
        assert "test.fail_without_changes" in next(iter(state.values()))
    salt["snapper.list_snapshots"].assert_not_called()


@pytest.mark.parametrize("description", ["", 'Before: "patching"\n$(date)', "false"])
def test_create_passes_description_as_text(salt, description):
    state = render("snapshots/create", salt, {"snapshot_description": description})
    create = state["snapper-create-snapshot"]["module.run"]
    assert {"name": "snapper.create_snapshot"} in create
    assert {"config": "root"} in create
    assert {"description": description} in create
    assert {"cleanup_algorithm": ""} in create
    assert {"require_in": [{"cmd": INVENTORY}]} in create
    assert {"success_retcodes": [1]} in state[INVENTORY]["cmd.run"]


@pytest.mark.parametrize("description", [123, "x" * 256, "bad\x00description"])
def test_invalid_description(salt, description):
    state = render("snapshots/create", salt, {"snapshot_description": description})
    assert "test.fail_without_changes" in state["snapper-create-snapshot"]


@pytest.mark.parametrize("number", [None, True, 0, -1, 3.5, "3", 2**32])
def test_invalid_snapshot_number(salt, number):
    state = render("snapshots/delete", salt, {"snapshot_number": number})
    assert "test.fail_without_changes" in state["snapper-delete-snapshots"]
    salt["snapper.list_snapshots"].assert_not_called()


def test_already_deleted_snapshot_only_refreshes_inventory(salt):
    state = render("snapshots/delete", salt, {"snapshot_number": 4})
    assert "test.nop" in state["snapper-delete-snapshots"]
    assert INVENTORY in state


@pytest.mark.parametrize("number", [3, 3.0])
def test_delete_passes_an_integer_id_to_snapper(salt, number):
    state = render("snapshots/delete", salt, {"snapshot_number": number})
    salt["snapper.list_snapshots"].assert_called_once_with(config="root")
    delete = state["snapper-delete-snapshots"]["module.run"]
    assert {"name": "snapper.delete_snapshot"} in delete
    assert {"config": "root"} in delete
    ids = next(arg["snapshots_ids"] for arg in delete if "snapshots_ids" in arg)
    assert ids == [3]
    assert isinstance(ids[0], int)
    assert {"require_in": [{"cmd": INVENTORY}]} in delete
    assert {"success_retcodes": [1]} in state[INVENTORY]["cmd.run"]
