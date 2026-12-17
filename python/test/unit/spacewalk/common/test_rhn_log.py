#  pylint: disable=missing-module-docstring
#
# Copyright (c) 2026 SUSE LLC
#
# This software is licensed to you under the GNU General Public License,
# version 2 (GPLv2). There is NO WARRANTY for this software, express or
# implied, including the implied warranties of MERCHANTABILITY or FITNESS
# FOR A PARTICULAR PURPOSE. You should have received a copy of GPLv2
# along with this software; if not, see
# http://www.gnu.org/licenses/old-licenses/gpl-2.0.txt.
#
# SPDX-License-Identifier: GPL-2.0-only
#
import time
from unittest.mock import patch

import pytest

from spacewalk.common import rhnLog


@pytest.fixture
def local_tz(monkeypatch, request):
    monkeypatch.setenv("TZ", request.param)
    time.tzset()
    yield
    monkeypatch.undo()
    time.tzset()


@pytest.mark.parametrize(
    "local_tz, timestamp, expected",
    [
        # 2026-10-30 13:58:11 UTC, after the switch to winter time
        ("Europe/Berlin", 1793368691, "2026/10/30 14:58:11 +01:00"),
        # 2026-07-01 12:00:00 UTC, summer time
        ("Europe/Berlin", 1782907200, "2026/07/01 14:00:00 +02:00"),
        # 2026-01-01 12:00:00 UTC, negative offset in winter
        ("America/New_York", 1767268800, "2026/01/01 07:00:00 -05:00"),
        # 2026-07-01 12:00:00 UTC, negative offset in summer
        ("America/New_York", 1782907200, "2026/07/01 08:00:00 -04:00"),
        # 2026-01-01 12:00:00 UTC, negative offset with minutes
        ("America/St_Johns", 1767268800, "2026/01/01 08:30:00 -03:30"),
        # 2026-01-01 12:00:00 UTC, no offset
        ("UTC", 1767268800, "2026/01/01 12:00:00 +00:00"),
    ],
    indirect=["local_tz"],
)
# pylint: disable-next=redefined-outer-name,unused-argument
def test_log_time_uses_offset_in_effect(local_tz, timestamp, expected):
    with patch("spacewalk.common.rhnLog.time.time", return_value=timestamp):
        assert rhnLog.log_time() == expected
