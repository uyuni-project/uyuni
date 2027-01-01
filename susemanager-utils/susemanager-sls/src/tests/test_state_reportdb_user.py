# SPDX-FileCopyrightText: 2027 Dev <289202632+hello-nika@users.noreply.github.com>
#
# SPDX-License-Identifier: Apache-2.0

# pylint: disable=missing-module-docstring
from unittest.mock import MagicMock, patch

import pytest

from . import mockery

mockery.setup_environment()

# pylint: disable-next=wrong-import-position
from ..states import reportdb_user


@pytest.mark.parametrize(
    "exists, test, deleted, result, comment",
    [
        (True, False, True, True, "User reporter deleted"),
        (True, True, False, None, "User reporter will be removed"),
        (False, False, False, True, "no change needed"),
        (False, True, False, True, "no change needed"),
    ],
)
def test_absent(exists, test, deleted, result, comment):
    run_all = MagicMock(return_value={"retcode": 0, "stdout": "", "stderr": ""})
    salt = {
        "postgres.user_exists": MagicMock(return_value=exists),
        "cmd.run_all": run_all,
    }
    with patch.object(reportdb_user, "__salt__", salt, create=True), patch.object(
        reportdb_user, "__opts__", {"test": test}, create=True
    ):
        ret = reportdb_user.absent("reporter", "secret")

    assert run_all.called == deleted
    assert ret["result"] is result
    assert ret["comment"] == comment
