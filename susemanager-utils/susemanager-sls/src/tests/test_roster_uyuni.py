# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: Apache-2.0

"""
Unit tests for the uyuni roster module.
"""

# pylint: disable=protected-access

import importlib.util
import logging
import sys

from collections import namedtuple
from pathlib import Path
from unittest.mock import MagicMock, patch

import pytest

from . import mockery

mockery.setup_environment()
sys.modules.setdefault("salt.loader", MagicMock())

ROSTER_PATH = Path(__file__).resolve().parents[2] / "modules" / "roster" / "uyuni.py"
_spec = importlib.util.spec_from_file_location("uyuni_roster", str(ROSTER_PATH))
roster = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(roster)

DB_CONFIG = {
    "db": "susemanager",
    "user": "spacewalk",
    "host": "db.example.com",
    "pass": "secret",
    "sslmode": "require",
}

Row = namedtuple(
    "Row",
    ["server_id", "minion_id", "ssh_push_port", "tunnel", "proxy_hostname", "ssh_port"],
)
FingerprintRow = namedtuple("FingerprintRow", ["fp"])

SSH = "/usr/bin/ssh"
PUSH_KEY = "/var/lib/spacewalk/mgrsshtunnel/.ssh/id_susemanager_ssh_push"
OWN_KEY = "/var/lib/salt/.ssh/mgr_ssh_id"


class OperationalError(Exception):
    """
    Stand-in for psycopg2.OperationalError.
    """


class Cursor:
    """
    Cursor returning the given rows, one at a time.
    """

    def __init__(self, rows):
        self.rows = list(rows)
        self.queries = []

    def execute(self, query):
        self.queries.append(query)

    def fetchone(self):
        return self.rows.pop(0) if self.rows else None


@pytest.fixture(name="cache", autouse=True)
def fixture_cache(monkeypatch):
    """
    Provide a fake Salt cache, a fake psycopg2 module and the TRACE log level
    that Salt normally adds to logging.
    """
    salt_cache = MagicMock()
    salt_cache.fetch.return_value = {}
    psycopg2 = MagicMock(OperationalError=OperationalError)
    monkeypatch.setattr(roster, "psycopg2", psycopg2, raising=False)
    monkeypatch.setattr(roster, "NamedTupleCursor", MagicMock(), raising=False)
    monkeypatch.setattr(roster, "log", MagicMock())
    monkeypatch.setattr(roster, "__opts__", {}, raising=False)
    monkeypatch.setattr(roster.salt.cache, "Cache", MagicMock(return_value=salt_cache))
    monkeypatch.setattr(logging, "TRACE", 5, raising=False)
    return salt_cache


def _roster(cursors=(), **config):
    uyuni_roster = roster.UyuniRoster(DB_CONFIG, config)
    uyuni_roster.db_connection.cursor.side_effect = list(cursors)
    return uyuni_roster


@pytest.mark.parametrize(
    "has_psycopg2, opts, expected",
    [
        (False, {}, (False, "psycopg2 is not available")),
        (True, {"postgres": {}}, (False, "Uyuni is not installed or configured")),
        (True, {"uyuni_roster": {}}, (False, "Uyuni is not installed or configured")),
        (True, {"postgres": {}, "uyuni_roster": {}}, "uyuni"),
    ],
)
def test_virtual(monkeypatch, has_psycopg2, opts, expected):
    monkeypatch.setattr(roster, "HAS_PSYCOPG2", has_psycopg2)
    monkeypatch.setattr(roster, "__opts__", opts, raising=False)

    assert roster.__virtual__() == expected


def test_init_defaults(cache):
    uyuni_roster = roster.UyuniRoster(DB_CONFIG, {})

    assert uyuni_roster.db_connect_str == (
        "dbname='susemanager' user='spacewalk' host='db.example.com' "
        "password='secret' sslmode='require'"
    )
    assert uyuni_roster.ssh_push_sudo_user == "root"
    assert uyuni_roster.ssh_push_port_https == 1233
    assert uyuni_roster.ssh_connect_timeout == 180
    assert uyuni_roster.java_hostname == "localhost"
    assert uyuni_roster.ssh_pre_flight_script is None
    roster.psycopg2.connect.assert_called_once_with(
        uyuni_roster.db_connect_str, cursor_factory=roster.NamedTupleCursor
    )
    cache.flush.assert_not_called()


def test_init_with_db_port(cache):
    db_config = dict(DB_CONFIG, port=5433)

    uyuni_roster = roster.UyuniRoster(db_config, {})

    assert "port='5433'" in uyuni_roster.db_connect_str
    cache.flush.assert_not_called()


def test_init_flushes_cache_on_config_change(cache):
    cache.fetch.return_value = {"minions": {"old": {}}, "config_hash": "outdated"}

    roster.UyuniRoster(DB_CONFIG, {"ssh_push_sudo_user": "admin"})

    cache.flush.assert_called_once_with("roster/uyuni")


def test_init_keeps_cache_with_same_config(cache):
    config = {"ssh_push_sudo_user": "admin"}
    config_hash = roster.UyuniRoster(DB_CONFIG, config).config_hash
    cache.fetch.return_value = {"minions": {"old": {}}, "config_hash": config_hash}

    roster.UyuniRoster(DB_CONFIG, config)

    cache.flush.assert_not_called()


def test_init_survives_db_connection_error(cache):
    roster.psycopg2.connect.side_effect = OperationalError("connection refused")

    uyuni_roster = roster.UyuniRoster(DB_CONFIG, {})

    assert not hasattr(uyuni_roster, "db_connection")
    roster.log.warning.assert_called_once()
    cache.flush.assert_not_called()


def test_ssh_minion_direct():
    minion = _roster()._get_ssh_minion(minion_id="min1.example.com")

    assert minion == {
        "host": "min1.example.com",
        "user": "root",
        "port": 22,
        "timeout": 180,
    }


def test_ssh_minion_tunnel():
    minion = _roster(ssh_push_port_https=1234)._get_ssh_minion(
        minion_id="min1.example.com", tunnel=True, ssh_push_port=2222
    )

    assert minion["port"] == 2222
    assert minion["minion_opts"] == {"master": "min1.example.com"}
    assert minion["remote_port_forwards"] == "1234:localhost:443"
    assert "ssh_options" not in minion


def test_ssh_minion_pre_flight_script():
    uyuni_roster = _roster(
        ssh_pre_flight_script="/srv/susemanager/salt-ssh/preflight.sh",
        ssh_use_salt_thin=True,
        host="uyuni.example.com",
    )

    direct = uyuni_roster._get_ssh_minion(minion_id="min1.example.com")
    tunnel = uyuni_roster._get_ssh_minion(minion_id="min1.example.com", tunnel=True)
    proxied = uyuni_roster._get_ssh_minion(
        minion_id="min1.example.com",
        proxies=[roster.Proxy("proxy1.example.com", 22)],
    )

    assert direct["ssh_pre_flight"] == "/srv/susemanager/salt-ssh/preflight.sh"
    assert direct["ssh_pre_flight_args"] == ["uyuni.example.com", 443, 1]
    assert tunnel["ssh_pre_flight_args"] == ["uyuni.example.com", 1233, 1]
    assert proxied["ssh_pre_flight_args"] == ["proxy1.example.com", 443, 1]


def test_ssh_options_through_one_proxy():
    minion = _roster()._get_ssh_minion(
        minion_id="min1.example.com",
        proxies=[roster.Proxy("proxy1.example.com", None)],
    )

    assert minion["ssh_options"] == [
        f"ProxyCommand='{SSH} -p 22 -i {OWN_KEY} -o StrictHostKeyChecking=no "
        "-o User=mgrsshtunnel -W min1.example.com:22 proxy1.example.com'"
    ]


def test_ssh_options_through_proxy_chain():
    minion = _roster()._get_ssh_minion(
        minion_id="min1.example.com",
        proxies=[
            roster.Proxy("proxy1.example.com", 22),
            roster.Proxy("proxy2.example.com", 2222),
        ],
        ssh_push_port=2200,
    )

    assert minion["ssh_options"] == [
        f"ProxyCommand='{SSH} -p 22 -i {OWN_KEY} -o StrictHostKeyChecking=no "
        "-o User=mgrsshtunnel  proxy1.example.com "
        f"{SSH} -p 2222 -i {PUSH_KEY} -o StrictHostKeyChecking=no "
        "-o User=mgrsshtunnel -W min1.example.com:2200 proxy2.example.com'"
    ]


def test_ssh_options_tunnel_through_proxy():
    minion = _roster(ssh_push_sudo_user="admin")._get_ssh_minion(
        minion_id="min1.example.com",
        proxies=[roster.Proxy("proxy1.example.com", 22)],
        tunnel=True,
    )

    assert minion["user"] == "admin"
    assert "remote_port_forwards" not in minion
    assert minion["ssh_options"] == [
        f"ProxyCommand='{SSH} -p 22 -i {OWN_KEY} -o StrictHostKeyChecking=no "
        "-o User=mgrsshtunnel  proxy1.example.com "
        f"{SSH} -i {PUSH_KEY} -o StrictHostKeyChecking=no -o User=admin "
        "-R 1233:localhost:443 min1.example.com "
        "ssh -i /home/admin/.ssh/mgr_own_id -W min1.example.com:22 "
        "-o StrictHostKeyChecking=no -o User=admin min1.example.com'"
    ]


ROWS = [
    Row(1, "min1.example.com", None, False, None, None),
    Row(2, "min2.example.com", 2222, True, "proxy2.example.com", 22),
    Row(2, "min2.example.com", 2222, True, "proxy1.example.com", 22),
    Row(3, "min3.example.com", None, False, "proxy1.example.com", 8022),
]


def test_targets(cache):
    uyuni_roster = _roster([Cursor([FingerprintRow("fp-new")]), Cursor(ROWS)])

    minions = uyuni_roster.targets()

    assert sorted(minions) == [
        "min1.example.com",
        "min2.example.com",
        "min3.example.com",
    ]
    assert minions["min1.example.com"] == uyuni_roster._get_ssh_minion(
        minion_id="min1.example.com"
    )
    assert minions["min2.example.com"] == uyuni_roster._get_ssh_minion(
        minion_id="min2.example.com",
        proxies=[
            roster.Proxy("proxy2.example.com", 22),
            roster.Proxy("proxy1.example.com", 22),
        ],
        tunnel=True,
        ssh_push_port=2222,
    )
    assert minions["min3.example.com"]["port"] == 22
    assert "-p 8022" in minions["min3.example.com"]["ssh_options"][0]
    cache.store.assert_called_once_with(
        "roster/uyuni",
        "minions",
        {"fp": "fp-new", "minions": minions, "config_hash": uyuni_roster.config_hash},
    )


def test_targets_without_minions(cache):
    uyuni_roster = _roster([Cursor([FingerprintRow(None)]), Cursor([])])

    assert not uyuni_roster.targets()
    cache.store.assert_called_once()


def test_targets_returns_cached_minions(cache):
    cached = {"min1.example.com": {"host": "min1.example.com"}}
    uyuni_roster = _roster([Cursor([FingerprintRow("fp-1")])])
    cache.fetch.return_value = {"fp": "fp-1", "minions": cached}

    assert uyuni_roster.targets() == cached
    assert uyuni_roster.db_connection.cursor.call_count == 1
    cache.store.assert_not_called()


def test_targets_refreshes_outdated_cache(cache):
    uyuni_roster = _roster([Cursor([FingerprintRow("fp-2")]), Cursor(ROWS)])
    cache.fetch.return_value = {"fp": "fp-1", "minions": {"old.example.com": {}}}

    minions = uyuni_roster.targets()

    assert "old.example.com" not in minions
    assert cache.store.call_args[0][2]["fp"] == "fp-2"


def test_targets_reconnects_after_db_error():
    failing = MagicMock()
    failing.execute.side_effect = OperationalError("server closed the connection")
    uyuni_roster = _roster(
        [failing, Cursor([FingerprintRow("fp-1")]), Cursor(ROWS[:1])]
    )

    assert list(uyuni_roster.targets()) == ["min1.example.com"]
    assert roster.psycopg2.connect.call_count == 2


def test_targets_uses_cache_when_db_is_unavailable(cache):
    cached = {"min1.example.com": {"host": "min1.example.com"}}
    failing = MagicMock()
    failing.execute.side_effect = OperationalError("server closed the connection")
    uyuni_roster = _roster([failing, failing])
    cache.fetch.return_value = {"fp": "fp-1", "minions": cached}

    assert uyuni_roster.targets() == cached
    cache.store.assert_not_called()


def test_module_targets_reuses_roster(cache, monkeypatch):
    context = {}
    matcher = MagicMock(return_value={"min1.example.com": {}})
    monkeypatch.setattr(roster, "__context__", context, raising=False)
    monkeypatch.setattr(
        roster, "__utils__", {"roster_matcher.targets": matcher}, raising=False
    )
    monkeypatch.setattr(
        roster, "__opts__", {"postgres": DB_CONFIG, "uyuni_roster": {}}, raising=False
    )

    with patch.object(
        roster.UyuniRoster, "targets", MagicMock(return_value={"min1": {}})
    ):
        assert roster.targets("min1*") == {"min1.example.com": {}}
        roster.targets("*", tgt_type="glob")

    assert isinstance(context["roster.uyuni"], roster.UyuniRoster)
    assert roster.psycopg2.connect.call_count == 1
    assert cache.fetch.call_count == 1
    matcher.assert_called_with({"min1": {}}, "*", "glob")
