# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: GPL-2.0-only

"""Unit tests for uyuni.common.rhnLib.parseDEBName"""

from uyuni.common.rhnLib import parseDEBName


def test_name_version_revision():
    assert parseDEBName("foo_1.0-2") == ("foo", None, "1.0", "2")


def test_epoch():
    assert parseDEBName("foo_3:1.0-2") == ("foo", "3", "1.0", "2")


def test_hyphen_in_upstream_version():
    assert parseDEBName("foo_1.0-beta-2") == ("foo", None, "1.0-beta", "2")


def test_version_without_revision():
    assert parseDEBName("foo_1.0") == ("foo", None, "1.0", "")


def test_no_version():
    assert parseDEBName("foo") == (None, None, None, None)
