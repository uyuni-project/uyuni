# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: Apache-2.0

"""
Tests for the mgractionchains execution module.
"""

import os
import sys
from unittest.mock import MagicMock, patch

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
