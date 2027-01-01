# SPDX-FileCopyrightText: 2027 Dev <289202632+hello-nika@users.noreply.github.com>
#
# SPDX-License-Identifier: Apache-2.0

# pylint: disable=missing-module-docstring
import importlib.util
import logging
import sys
from collections import namedtuple
from pathlib import Path
from unittest.mock import MagicMock, patch

from . import mockery

mockery.setup_environment()
sys.modules.setdefault("salt.loader", MagicMock())

_path = Path(__file__).resolve().parents[2] / "modules" / "roster" / "uyuni.py"
_spec = importlib.util.spec_from_file_location("uyuni_roster", str(_path))
roster = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(roster)

Row = namedtuple(
    "Row", "server_id minion_id ssh_push_port tunnel proxy_hostname ssh_port"
)


def test_targets_keeps_every_proxy_of_the_path():
    fingerprint = MagicMock()
    fingerprint.fetchone.return_value.fp = "new"
    minions = MagicMock()
    minions.fetchone.side_effect = [
        Row(1, "min1", None, False, "outer-proxy", 22),
        Row(1, "min1", None, False, "inner-proxy", 22),
        Row(2, "min2", None, False, "outer-proxy", 22),
        None,
    ]
    # Skip the constructor, it connects to the database
    uyuni_roster = roster.UyuniRoster.__new__(roster.UyuniRoster)
    uyuni_roster.cache = MagicMock()
    uyuni_roster.cache.fetch.return_value = {}
    uyuni_roster.config_hash = "hash"

    with patch.object(roster, "log", MagicMock()), patch.object(
        logging, "TRACE", 5, create=True
    ), patch.object(
        uyuni_roster, "_execute_query", side_effect=[fingerprint, minions]
    ), patch.object(
        uyuni_roster, "_get_ssh_minion", return_value={}
    ) as get_ssh_minion:
        uyuni_roster.targets()

    proxies = [
        [proxy.hostname for proxy in call[1]["proxies"]]
        for call in get_ssh_minion.call_args_list
    ]
    assert proxies == [["outer-proxy", "inner-proxy"], ["outer-proxy"]]
