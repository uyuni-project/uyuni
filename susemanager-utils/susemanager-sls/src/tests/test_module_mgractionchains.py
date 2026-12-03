# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: Apache-2.0

"""
Tests for the mgractionchains execution module.
"""

import sys
from unittest.mock import MagicMock, patch

from . import mockery

mockery.setup_environment()
for module in ("salt.syspaths", "salt.utils.yamlloader", "salt.utils.files"):
    sys.modules.setdefault(module, MagicMock())

# pylint: disable-next=wrong-import-position
from ..modules import mgractionchains

mgractionchains.__salt__ = {}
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
