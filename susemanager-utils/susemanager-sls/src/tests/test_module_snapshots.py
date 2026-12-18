# SPDX-FileCopyrightText: 2026 Jamal Raza Ansari <asjamalraza@gmail.com>
#
# SPDX-License-Identifier: Apache-2.0

"""Tests for the operations used by the Btrfs Snapshots page."""

import json
from pathlib import Path
from unittest.mock import Mock

import pytest
import yaml
from jinja2 import Environment, FileSystemLoader
from salt.exceptions import CommandExecutionError

from ..modules import snapshots

SALT_STATES = Path(__file__).resolve().parents[2] / "salt"


class DBusError(Exception):
    """A failure reported by Snapper over D-Bus."""


def response(stdout="", retcode=0, stderr=""):
    """Create a cmd.run_all result."""
    return {"stdout": stdout, "retcode": retcode, "stderr": stderr}


@pytest.fixture(name="snapper")
def mock_snapper(monkeypatch):
    """Provide Salt's Snapper APIs and the D-Bus fields they omit."""
    proxy = Mock()
    proxy.GetActiveSnapshot.return_value = True, 1
    proxy.GetDefaultSnapshot.return_value = True, 2
    proxy.GetUsedSpace.return_value = 4096
    dbus = Mock(DBusException=DBusError)
    dbus.Interface.return_value = proxy

    metadata = {
        "type": "single",
        "timestamp": 1765828800,
        "user": "root",
        "description": "",
        "cleanup": "",
        "userdata": {},
    }
    functions = {
        "cmd.run_all": Mock(return_value=response("btrfs\n")),
        "snapper.list_configs": Mock(return_value={"root": {"SUBVOLUME": "/"}}),
        "snapper.list_snapshots": Mock(
            return_value=[
                dict(metadata, id=0),
                dict(metadata, id=1),
                dict(metadata, id=2),
                dict(metadata, id=3, type="post", pre=2, userdata={"important": "yes"}),
            ]
        ),
        "snapper.create_snapshot": Mock(return_value=4),
        "snapper.delete_snapshot": Mock(),
    }
    monkeypatch.setattr(snapshots, "__salt__", functions)
    monkeypatch.setattr(snapshots, "dbus", dbus)
    return functions, proxy


def test_inventory_only_checks_btrfs_root(snapper):
    functions, _ = snapper
    functions["cmd.run_all"].return_value = response("ext4\n")
    assert snapshots.inventory() == ""
    functions["snapper.list_configs"].assert_not_called()


def test_inventory_ignores_a_root_config_for_another_path(snapper):
    functions, _ = snapper
    functions["snapper.list_configs"].return_value = {"root": {"SUBVOLUME": "/home"}}
    assert snapshots.inventory() == ""
    functions["snapper.list_snapshots"].assert_not_called()


def test_inventory_without_salt_snapper_is_optional(snapper):
    functions, _ = snapper
    del functions["snapper.list_configs"]
    assert snapshots.inventory() == ""
    functions["cmd.run_all"].assert_not_called()


def test_inventory_keeps_boot_flags_and_snapshot_details(snapper):
    functions, _ = snapper
    first, second, third = json.loads(snapshots.inventory())["root"]
    functions["snapper.list_snapshots"].assert_called_once_with(config="root")
    assert (first["number"], first["active"], first["default"]) == (1, True, False)
    assert (second["number"], second["active"], second["default"]) == (2, False, True)
    assert third["pre-number"] == 2
    assert third["userdata"] == {"important": "yes"}
    assert third["used-space"] == 4096


def test_inventory_includes_a_root_without_saved_snapshots(snapper):
    functions, _ = snapper
    functions["snapper.list_snapshots"].return_value = [{"id": 0}]
    assert json.loads(snapshots.inventory()) == {"root": []}


def test_inventory_keeps_boot_flags_when_quotas_are_unavailable(snapper):
    _, proxy = snapper
    proxy.CalculateUsedSpace.side_effect = DBusError("quota unavailable")
    first = json.loads(snapshots.inventory())["root"][0]
    assert first["active"]
    assert "used-space" not in first
    proxy.GetUsedSpace.assert_not_called()


def test_create_passes_description_to_salt_snapper(snapper):
    functions, _ = snapper
    description = 'Before patching: "$(date)"'
    result = snapshots.create(description)
    assert result["number"] == "4"
    assert json.loads(result["snapshots"])["root"]
    functions["snapper.create_snapshot"].assert_called_once_with(
        config="root", description=description, cleanup_algorithm=""
    )


def test_create_remains_successful_if_the_followup_list_fails(snapper):
    functions, _ = snapper
    functions["snapper.list_snapshots"].side_effect = CommandExecutionError(
        "cannot list"
    )
    assert snapshots.create() == {"number": "4", "snapshots": ""}


@pytest.mark.parametrize("number", [0, True, -1, 3.5, "3"])
def test_delete_rejects_invalid_snapshot_numbers(snapper, number):
    functions, _ = snapper
    with pytest.raises(CommandExecutionError, match="positive snapshot number"):
        snapshots.delete(number)
    functions["snapper.delete_snapshot"].assert_not_called()


@pytest.mark.parametrize("number", [1, 2])
def test_delete_refuses_current_boot_and_next_boot_snapshots(snapper, number):
    functions, _ = snapper
    with pytest.raises(CommandExecutionError, match="active or the next boot default"):
        snapshots.delete(number)
    functions["snapper.delete_snapshot"].assert_not_called()


def test_delete_fails_when_the_boot_status_is_unavailable(snapper):
    functions, proxy = snapper
    proxy.GetDefaultSnapshot.side_effect = DBusError("cannot read default")
    with pytest.raises(
        CommandExecutionError, match="Could not read Snapper boot status"
    ):
        snapshots.delete(3)
    functions["snapper.delete_snapshot"].assert_not_called()


def test_delete_does_not_repeat_an_already_completed_removal(snapper):
    functions, _ = snapper
    result = snapshots.delete(4)
    assert result["number"] == 4
    assert json.loads(result["snapshots"])["root"]
    functions["snapper.delete_snapshot"].assert_not_called()


@pytest.mark.parametrize("number", [3, 3.0])
def test_delete_returns_the_updated_inventory(snapper, number):
    functions, _ = snapper
    listing = functions["snapper.list_snapshots"]
    current = listing.return_value
    listing.side_effect = [current, current[:-1]]
    result = snapshots.delete(number)
    functions["snapper.delete_snapshot"].assert_called_once_with([3], config="root")
    assert result["number"] == 3
    assert [entry["number"] for entry in json.loads(result["snapshots"])["root"]] == [
        1,
        2,
    ]


@pytest.mark.parametrize(
    "os_family, transactional", [("Suse", True), ("Suse", False), ("Debian", False)]
)
def test_profile_and_refresh_share_the_inventory(os_family, transactional):
    grains = {"kernel": "Linux", "os_family": os_family, "transactional": transactional}
    jinja = Environment(loader=FileSystemLoader(str(SALT_STATES)))
    for state_name in ("packages/profileupdate.sls", "snapshots/refresh.sls"):
        state = yaml.safe_load(
            jinja.get_template(state_name).render(grains=grains, pillar={})
        )
        assert "snapshots.inventory" in state["include"]
        assert not any("snapper" in key for key in state)


@pytest.mark.parametrize(
    "operation, argument, value",
    [("create", "description", 'Patch window: "kernel"\n🚀'), ("delete", "number", 3)],
)
def test_snapshot_state_passes_pillar_to_salt_module(operation, argument, value):
    state_file = SALT_STATES / "snapshots" / (operation + ".sls")
    jinja = Environment()
    # JSON scalar syntax is valid YAML and works with the suite's Salt module mocks.
    jinja.filters.update(
        yaml_dquote=lambda text: json.dumps(str(text), ensure_ascii=False),
        yaml_encode=lambda scalar: json.dumps(scalar, ensure_ascii=False),
    )
    state = yaml.safe_load(
        jinja.from_string(state_file.read_text()).render(
            pillar={"snapshot_" + argument: value}, grains={}
        )
    )
    definition = next(
        definition for state_id, definition in state.items() if state_id != "include"
    )
    args = {
        key: item for entry in definition["module.run"] for key, item in entry.items()
    }
    assert args["name"] == f"snapshots.{operation}"
    assert isinstance(args[argument], type(value))
    assert args[argument] == value
