# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: Apache-2.0

"""
Unit tests for the reportdb_user state module.
"""

# pylint: disable=redefined-outer-name

from unittest.mock import MagicMock, patch

import pytest

from . import mockery

mockery.setup_environment()

# pylint: disable-next=wrong-import-position
from ..states import reportdb_user

SETUP_CMD = [
    "uyuni-setup-reportdb-user",
    "--non-interactive",
    "--dbuser",
    "reporter",
    "--dbpassword",
    "secret",
]


@pytest.fixture
def salt_mock():
    functions = {
        "postgres.user_exists": MagicMock(return_value=False),
        "cmd.run_all": MagicMock(
            return_value={"retcode": 0, "stdout": "", "stderr": ""}
        ),
    }
    with patch.object(reportdb_user, "__salt__", functions, create=True), patch.object(
        reportdb_user, "__opts__", {"test": False}, create=True
    ):
        yield functions


def test_virtual():
    with patch.object(
        reportdb_user, "__grains__", {"is_mgr_server": True}, create=True
    ), patch.object(
        reportdb_user, "__salt__", {"postgres.user_exists": MagicMock()}, create=True
    ):
        assert reportdb_user.__virtual__() == "reportdb_user"


def test_virtual_not_a_server():
    with patch.object(reportdb_user, "__grains__", {}, create=True), patch.object(
        reportdb_user, "__salt__", {"postgres.user_exists": MagicMock()}, create=True
    ):
        assert reportdb_user.__virtual__() == (False, "Minion is not a mgr server")


def test_virtual_without_postgres_module():
    with patch.object(
        reportdb_user, "__grains__", {"is_mgr_server": True}, create=True
    ), patch.object(reportdb_user, "__salt__", {}, create=True):
        result = reportdb_user.__virtual__()

    assert result[0] is False
    assert "postgres" in result[1]


def test_present_adds_missing_user(salt_mock):
    ret = reportdb_user.present("reporter", "secret")

    salt_mock["postgres.user_exists"].assert_called_once_with("reporter")
    salt_mock["cmd.run_all"].assert_called_once_with(SETUP_CMD + ["--add"])
    assert ret == {
        "name": "reporter",
        "changes": {},
        "result": True,
        "comment": "User reporter with password set",
    }


def test_present_modifies_existing_user(salt_mock):
    salt_mock["postgres.user_exists"].return_value = True

    ret = reportdb_user.present("reporter", "secret")

    salt_mock["cmd.run_all"].assert_called_once_with(SETUP_CMD + ["--modify"])
    assert ret["result"] is True


@pytest.mark.parametrize(
    "output, expected",
    [
        ({"stdout": "out", "stderr": "err"}, "Failed to set the user. err"),
        ({"stdout": "out", "stderr": ""}, "Failed to set the user. out"),
    ],
)
def test_present_reports_command_failure(salt_mock, output, expected):
    salt_mock["cmd.run_all"].return_value = dict(output, retcode=1)

    ret = reportdb_user.present("reporter", "secret")

    assert ret["result"] is False
    assert ret["comment"] == expected


def test_present_reports_exception(salt_mock):
    salt_mock["postgres.user_exists"].side_effect = RuntimeError("db is down")

    ret = reportdb_user.present("reporter", "secret")

    assert ret["result"] is False
    assert ret["comment"] == "db is down"
    salt_mock["cmd.run_all"].assert_not_called()


def test_present_test_mode(salt_mock):
    with patch.object(reportdb_user, "__opts__", {"test": True}, create=True):
        ret = reportdb_user.present("reporter", "secret")

    assert ret["result"] is None
    assert ret["comment"] == "User reporter with password will be set"
    salt_mock["postgres.user_exists"].assert_not_called()
    salt_mock["cmd.run_all"].assert_not_called()


def test_absent_deletes_existing_user(salt_mock):
    salt_mock["postgres.user_exists"].return_value = True

    ret = reportdb_user.absent("reporter", "secret")

    salt_mock["cmd.run_all"].assert_called_once_with(SETUP_CMD + ["--delete"])
    assert ret == {
        "name": "reporter",
        "changes": {},
        "result": True,
        "comment": "User reporter deleted",
    }


def test_absent_missing_user(salt_mock):
    ret = reportdb_user.absent("reporter", "secret")

    salt_mock["cmd.run_all"].assert_not_called()
    assert ret["result"] is True
    assert ret["comment"] == "User reporter is already absent"


def test_absent_reports_command_failure(salt_mock):
    salt_mock["postgres.user_exists"].return_value = True
    salt_mock["cmd.run_all"].return_value = {
        "retcode": 1,
        "stdout": "",
        "stderr": "role is in use",
    }

    ret = reportdb_user.absent("reporter", "secret")

    assert ret["result"] is False
    assert ret["comment"] == "Failed to delete the user. role is in use"


def test_absent_reports_exception(salt_mock):
    salt_mock["postgres.user_exists"].side_effect = RuntimeError("db is down")

    ret = reportdb_user.absent("reporter", "secret")

    assert ret["result"] is False
    assert ret["comment"] == "db is down"


def test_absent_test_mode(salt_mock):
    with patch.object(reportdb_user, "__opts__", {"test": True}, create=True):
        ret = reportdb_user.absent("reporter", "secret")

    assert ret["result"] is None
    assert ret["comment"] == "User reporter will be removed"
    salt_mock["cmd.run_all"].assert_not_called()
