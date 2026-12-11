# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: Apache-2.0

"""Tests for the operations used by the Btrfs Snapshots page."""

import json
from pathlib import Path
from unittest.mock import Mock

import pytest
import yaml
from jinja2 import Environment
from salt.exceptions import CommandExecutionError
from salt.states import module
from salt.utils.yamlencoding import yaml_dquote, yaml_encode

from ..modules import snapshots


ROOT_CONFIG = 'config,subvolume\n"root","/"\n'
ROOT_SNAPSHOTS = json.dumps(
    {
        "root": [
            {"number": 0},
            {"number": 1, "active": True},
            {"number": 2, "default": True},
            {"number": 3},
        ]
    }
)


def response(stdout="", retcode=0, stderr=""):
    """Create a cmd.run_all result."""
    return {"stdout": stdout, "retcode": retcode, "stderr": stderr}


@pytest.fixture(name="runner")
def mock_runner(monkeypatch):
    """Mock the commands that detect a supported root filesystem."""
    mock = Mock()
    monkeypatch.setitem(snapshots.__salt__, "cmd.run_all", mock)
    return mock


def test_inventory_only_checks_btrfs_root(runner):
    runner.side_effect = [response("ext4\n")]
    assert snapshots.inventory() == ""
    assert runner.call_count == 1


def test_inventory_ignores_a_root_config_for_another_path(runner):
    runner.side_effect = [
        response("btrfs\n"),
        response("config,subvolume\nroot,/home\n"),
    ]
    assert snapshots.inventory() == ""
    assert runner.call_count == 2


def test_inventory_includes_a_root_without_saved_snapshots(runner):
    data = '{"root":[{"number":0}]}'
    runner.side_effect = [response("btrfs\n"), response(ROOT_CONFIG), response(data)]
    assert snapshots.inventory() == data


def test_create_passes_the_description_as_one_argument(runner):
    description = 'Before patching: "$(date)"'
    runner.side_effect = [
        response("btrfs\n"),
        response(ROOT_CONFIG),
        response("4\n"),
        response(ROOT_SNAPSHOTS),
    ]
    assert snapshots.create(description) == {"number": "4", "snapshots": ROOT_SNAPSHOTS}
    runner.assert_any_call(
        [
            "snapper",
            "--no-dbus",
            "--config",
            "root",
            "create",
            "--type",
            "single",
            "--print-number",
            "--description",
            description,
        ],
        python_shell=False,
    )


def test_create_remains_successful_if_the_followup_list_fails(runner):
    runner.side_effect = [
        response("btrfs\n"),
        response(ROOT_CONFIG),
        response("4\n"),
        response(retcode=1, stderr="cannot list snapshots"),
    ]
    assert snapshots.create() == {"number": "4", "snapshots": ""}


@pytest.mark.parametrize("number", [0, True, -1, 3.5, "3"])
def test_delete_rejects_invalid_snapshot_numbers(runner, number):
    with pytest.raises(CommandExecutionError, match="positive snapshot number"):
        snapshots.delete(number)
    runner.assert_not_called()


@pytest.mark.parametrize("number", [1, 2])
def test_delete_refuses_current_boot_and_next_boot_snapshots(runner, number):
    runner.side_effect = [
        response("btrfs\n"),
        response(ROOT_CONFIG),
        response(ROOT_SNAPSHOTS),
    ]
    with pytest.raises(CommandExecutionError, match="active or the next boot default"):
        snapshots.delete(number)
    assert runner.call_count == 3


def test_delete_refuses_invalid_inventory(runner):
    runner.side_effect = [
        response("btrfs\n"),
        response(ROOT_CONFIG),
        response('{"root":null}'),
    ]
    with pytest.raises(CommandExecutionError, match="Could not read"):
        snapshots.delete(3)
    assert runner.call_count == 3


def test_delete_does_not_repeat_an_already_completed_removal(runner):
    runner.side_effect = [
        response("btrfs\n"),
        response(ROOT_CONFIG),
        response(ROOT_SNAPSHOTS),
    ]
    assert snapshots.delete(4) == {"number": 4, "snapshots": ROOT_SNAPSHOTS}
    assert runner.call_count == 3


@pytest.mark.parametrize("number", [3, 3.0])
def test_delete_returns_the_updated_inventory(runner, number):
    updated = '{"root":[]}'
    runner.side_effect = [
        response("btrfs\n"),
        response(ROOT_CONFIG),
        response(ROOT_SNAPSHOTS),
        response(),
        response(updated),
    ]
    assert snapshots.delete(number) == {"number": 3, "snapshots": updated}
    runner.assert_any_call(
        ["snapper", "--no-dbus", "--config", "root", "delete", "3"], python_shell=False
    )


@pytest.mark.parametrize(
    "operation, argument, value",
    [("create", "description", 'Patch window: "kernel"\n🚀'), ("delete", "number", 3)],
)
def test_snapshot_state_passes_pillar_to_salt_module(
    monkeypatch, operation, argument, value
):
    state_file = (
        Path(__file__).resolve().parents[2]
        / "salt"
        / "snapshots"
        / (operation + ".sls")
    )
    jinja = Environment()
    jinja.filters.update(yaml_dquote=yaml_dquote, yaml_encode=yaml_encode)
    state = yaml.safe_load(
        jinja.from_string(state_file.read_text()).render(
            pillar={"snapshot_" + argument: value}, grains={}
        )
    )
    state_id, definition = next(
        entry for entry in state.items() if entry[0] != "include"
    )
    args = {
        key: item for entry in definition["module.run"] for key, item in entry.items()
    }
    output = {"number": 3, "snapshots": ROOT_SNAPSHOTS}

    # Use a real function signature so Salt has the same argument binding as on the minion.
    def create(description=""):
        assert description == value
        return output

    def delete(number=None):
        assert number == value
        return output

    monkeypatch.setattr(
        module,
        "__salt__",
        {"snapshots.create": create, "snapshots.delete": delete},
        raising=False,
    )
    monkeypatch.setattr(module, "__opts__", {"test": False}, raising=False)
    monkeypatch.setattr(module, "__low__", {"__id__": state_id}, raising=False)
    result = module.run(**args)
    assert result["result"] is True
    assert result["changes"] == {"ret": output}
