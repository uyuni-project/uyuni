# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: Apache-2.0

"""
Tests for the mgractionchains execution module.
"""

import os
import sys
from unittest.mock import MagicMock, patch

import pytest
import yaml

from . import mockery

mockery.setup_environment()
for module in ("salt.syspaths", "salt.utils.yamlloader", "salt.utils.files"):
    sys.modules.setdefault(module, MagicMock())

# pylint: disable-next=wrong-import-position
from ..modules import mgractionchains

mgractionchains.__salt__ = {}
mgractionchains.__grains__ = {}
mgractionchains.log = MagicMock()


def _schedule_next_chunk(state_function, reboot_required):
    return {
        "schedule_next_chunk": {
            state_function: [
                {"name": "mgractionchains.next"},
                {"actionchain_id": 5},
                {"chunk": 2},
                {"reboot_required": reboot_required},
            ]
        }
    }


def _check_reboot_required(sls_content):
    with patch.dict(
        mgractionchains.__salt__,
        {"cp.cache_file": MagicMock(return_value="/tmp/chunk.sls")},
    ), patch.object(mgractionchains, "_read_sls_file", return_value=sls_content):
        return mgractionchains.check_reboot_required(
            "actionchains.actionchain_5_machineid_1"
        )


def test_check_reboot_required_module_run():
    assert _check_reboot_required(_schedule_next_chunk("module.run", True)) is True
    assert _check_reboot_required(_schedule_next_chunk("module.run", False)) is False


def test_check_reboot_required_mgrcompat_module_run():
    assert (
        _check_reboot_required(_schedule_next_chunk("mgrcompat.module_run", True))
        is True
    )


def test_check_reboot_required_without_next_chunk():
    assert _check_reboot_required({"mgr_actionchain_5_action_42_chunk_1": {}}) is False
    assert _check_reboot_required(None) is False


def test_check_reboot_required_unknown_state_function():
    assert _check_reboot_required(_schedule_next_chunk("cmd.run", True)) is False


def _resume(chunk_sls_content, stored_reboot_required):
    """
    Resume on a transactional minion and return the mocked transactional_update functions.
    """
    conf = {
        "next_chunk": "actionchains.actionchain_5_machineid_2",
        "actionchain_id": 5,
        "reboot_required": stored_reboot_required,
    }
    salt_functions = {
        "cp.cache_file": MagicMock(return_value="/tmp/chunk.sls"),
        "transactional_update.sls": MagicMock(return_value={}),
        "transactional_update.reboot": MagicMock(),
    }
    with patch.dict(mgractionchains.__salt__, salt_functions), patch.dict(
        mgractionchains.__grains__, {"transactional": True}, clear=True
    ), patch.object(
        mgractionchains, "_read_next_ac_chunk", return_value=conf
    ), patch.object(
        mgractionchains, "_read_sls_file", return_value=chunk_sls_content
    ), patch.dict(
        os.environ, {}, clear=True
    ):
        mgractionchains.resume()
    return salt_functions


def test_resume_does_not_reboot_again_after_the_last_chunk():
    # the stored flag is the reboot that ended the previous chunk and is already done
    salt_functions = _resume({"mgr_actionchain_5_action_42_chunk_2": {}}, True)

    salt_functions["transactional_update.sls"].assert_called_once()
    salt_functions["transactional_update.reboot"].assert_not_called()


def test_resume_reboots_if_the_chunk_ends_with_a_reboot():
    salt_functions = _resume(_schedule_next_chunk("module.run", True), False)

    salt_functions["transactional_update.reboot"].assert_called_once()


@pytest.fixture(name="minion")
def fixture_minion(tmp_path):
    """
    Run the module on a regular minion with its configuration in tmp_path.
    """
    salt_functions = {
        "state.sls": MagicMock(return_value={"state": {"result": True}}),
        "saltutil.sync_states": MagicMock(),
        "saltutil.sync_modules": MagicMock(),
        "status.uptime": MagicMock(return_value={"since_iso": "2026-12-01T10:00:00"}),
    }
    with patch.dict(mgractionchains.__salt__, salt_functions, clear=True), patch.dict(
        mgractionchains.__grains__, {"machine_id": "machineid"}, clear=True
    ), patch.object(
        mgractionchains, "__opts__", {"conf_dir": str(tmp_path)}, create=True
    ), patch.object(
        mgractionchains.salt.config,
        "DEFAULT_MINION_OPTS",
        {"default_include": "minion.d/*.conf"},
    ), patch.object(
        mgractionchains, "fopen", open
    ), patch.object(
        mgractionchains, "SaltYamlSafeLoader", yaml.SafeLoader
    ), patch.dict(
        os.environ, {}, clear=True
    ):
        yield mgractionchains.__salt__, tmp_path / "minion.d" / "_mgractionchains.conf"


def _write_conf(path, content):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(yaml.dump(content), encoding="utf-8")


def test_virtual():
    with patch.dict(mgractionchains.__salt__, {"state.sls": MagicMock()}, clear=True):
        assert mgractionchains.__virtual__() == "mgractionchains"

    with patch.dict(mgractionchains.__salt__, {}, clear=True):
        assert mgractionchains.__virtual__() == (False, "state.sls is not available")


@pytest.mark.parametrize(
    "opts, expected",
    [
        ({"conf_dir": "/etc/venv-salt-minion"}, "/etc/venv-salt-minion/minion.d"),
        ({"conf_file": "/etc/salt/custom/minion"}, "/etc/salt/custom/minion.d"),
        ({}, "/etc/salt/minion.d"),
        (
            {"conf_dir": "/etc/salt", "default_include": "include.d/*.conf"},
            "/etc/salt/include.d",
        ),
    ],
)
def test_storage_file_path(opts, expected):
    with patch.object(mgractionchains, "__opts__", opts, create=True), patch.object(
        mgractionchains.salt.syspaths, "CONFIG_DIR", "/etc/salt"
    ), patch.object(
        mgractionchains.salt.config,
        "DEFAULT_MINION_OPTS",
        {"default_include": "minion.d/*.conf"},
    ):
        # pylint: disable-next=protected-access
        path = mgractionchains._get_ac_storage_filenamepath()

    assert path == expected + "/_mgractionchains.conf"


def test_next_persists_the_next_chunk(minion):
    _, conf = minion

    ret = mgractionchains.next(
        5,
        2,
        next_action_id=43,
        current_action_id=42,
        ssh_extra_filerefs="salt://formula",
        reboot_required=True,
    )

    expected = {
        "next_chunk": "actionchains.actionchain_5_machineid_2",
        "actionchain_id": 5,
        "next_action_id": 43,
        "current_action_id": 42,
        "ssh_extra_filerefs": "salt://formula",
        "reboot_required": True,
        "persist_boot_time": "2026-12-01T10:00:00",
    }
    assert ret == expected
    assert yaml.safe_load(conf.read_text(encoding="utf-8")) == expected


def test_next_skips_unset_values(minion):
    _, conf = minion

    mgractionchains.next(5, 3)

    assert yaml.safe_load(conf.read_text(encoding="utf-8")) == {
        "next_chunk": "actionchains.actionchain_5_machineid_3",
        "actionchain_id": 5,
        "persist_boot_time": "2026-12-01T10:00:00",
    }


def test_get_pending_resume(minion):
    _, conf = minion
    assert mgractionchains.get_pending_resume() == {}

    _write_conf(conf, {"next_chunk": "actionchains.actionchain_5_machineid_2"})

    assert mgractionchains.get_pending_resume() == {
        "next_chunk": "actionchains.actionchain_5_machineid_2",
        "current_boot_time": "2026-12-01T10:00:00",
    }
    assert conf.exists()


def test_read_invalid_storage_file(minion):
    _, conf = minion
    conf.parent.mkdir()
    conf.write_text("next_chunk: actionchains: 5\n", encoding="utf-8")

    with pytest.raises(mgractionchains.CommandExecutionError, match="Error processing"):
        mgractionchains.get_pending_resume()


def test_start(minion):
    salt_functions, _ = minion

    ret = mgractionchains.start(5)

    assert ret == {"state": {"result": True}}
    salt_functions["saltutil.sync_states"].assert_called_once_with()
    salt_functions["saltutil.sync_modules"].assert_called_once_with()
    salt_functions["state.sls"].assert_called_once_with(
        "actionchains.actionchain_5_machineid_1", queue=True
    )


def test_start_continues_when_sync_fails(minion):
    salt_functions, _ = minion
    salt_functions["saltutil.sync_states"].side_effect = RuntimeError("no master")

    mgractionchains.start(5)

    salt_functions["state.sls"].assert_called_once()


def test_start_refuses_a_second_action_chain(minion):
    salt_functions, conf = minion
    _write_conf(conf, {"next_chunk": "actionchains.actionchain_4_machineid_2"})

    with pytest.raises(mgractionchains.CommandExecutionError, match="'5' cannot be"):
        mgractionchains.start(5)

    salt_functions["state.sls"].assert_not_called()


def test_start_raises_on_state_errors(minion):
    salt_functions, _ = minion
    salt_functions["state.sls"].return_value = ["Rendering SLS failed"]

    with pytest.raises(mgractionchains.CommandExecutionError):
        mgractionchains.start(5)


def test_start_on_transactional_system(minion):
    salt_functions, _ = minion
    salt_functions["transactional_update.sls"] = MagicMock(return_value={})
    salt_functions["transactional_update.reboot"] = MagicMock()
    mgractionchains.__grains__["transactional"] = True

    with patch.object(
        mgractionchains, "check_reboot_required", MagicMock(return_value=True)
    ):
        mgractionchains.start(5)

    salt_functions["transactional_update.sls"].assert_called_once_with(
        "actionchains.actionchain_5_machineid_1",
        queue=True,
        activate_transaction=False,
    )
    salt_functions["state.sls"].assert_not_called()
    salt_functions["transactional_update.reboot"].assert_called_once_with()


def test_start_inside_a_transaction(minion):
    salt_functions, _ = minion
    salt_functions["transactional_update.sls"] = MagicMock()
    mgractionchains.__grains__["transactional"] = True
    os.environ["TRANSACTIONAL_UPDATE"] = "true"

    with patch.object(
        mgractionchains, "check_reboot_required", MagicMock(return_value=False)
    ):
        mgractionchains.start(5)

    salt_functions["state.sls"].assert_called_once()
    salt_functions["transactional_update.sls"].assert_not_called()


def test_resume(minion):
    salt_functions, conf = minion
    _write_conf(conf, {"next_chunk": "actionchains.actionchain_5_machineid_2"})

    assert mgractionchains.resume() == {"state": {"result": True}}

    salt_functions["state.sls"].assert_called_once_with(
        "actionchains.actionchain_5_machineid_2", queue=True
    )
    assert not conf.exists()


def test_resume_without_pending_chunk(minion):
    salt_functions, _ = minion

    assert mgractionchains.resume() == {}
    salt_functions["state.sls"].assert_not_called()


def test_resume_with_malformed_storage_file(minion):
    salt_functions, conf = minion
    _write_conf(conf, ["actionchains.actionchain_5_machineid_2"])

    with pytest.raises(mgractionchains.CommandExecutionError, match="Malformed"):
        mgractionchains.resume()

    salt_functions["state.sls"].assert_not_called()


def test_clean(minion):
    _, conf = minion
    _write_conf(conf, {"next_chunk": "actionchains.actionchain_5_machineid_2"})

    assert mgractionchains.clean(5, 42, True) == {
        "success": True,
        "actionchain_id": 5,
        "current_action_id": 42,
        "reboot_required": True,
    }
    assert not conf.exists()


@pytest.mark.usefixtures("minion")
def test_clean_without_pending_chunk():
    assert mgractionchains.clean() == {"success": True}
