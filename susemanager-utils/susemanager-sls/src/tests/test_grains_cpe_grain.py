# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: Apache-2.0

"""
Unit tests for the cpe grain.
"""

# pylint: disable=protected-access

import re

from unittest.mock import MagicMock, patch

import pytest

from ..grains import cpe_grain

LEAP_OS_RELEASE = """NAME="openSUSE Leap"
VERSION="15.6"
ID="opensuse-leap"
ID_LIKE="suse opensuse"
VERSION_ID='15.6'
PRETTY_NAME="openSUSE Leap 15.6"
CPE_NAME="cpe:/o:opensuse:leap:15.6"
"""


def test_parse_os_release(tmp_path):
    os_release = tmp_path / "os-release"
    os_release.write_text(LEAP_OS_RELEASE, encoding="utf-8")

    ret = cpe_grain._parse_os_release(str(os_release))

    assert ret["NAME"] == "openSUSE Leap"
    assert ret["ID"] == "opensuse-leap"
    assert ret["ID_LIKE"] == "suse opensuse"
    assert ret["VERSION_ID"] == "15.6"
    assert ret["PRETTY_NAME"] == "openSUSE Leap 15.6"
    assert ret["CPE_NAME"] == "cpe:/o:opensuse:leap:15.6"


def test_parse_os_release_unescapes_values(tmp_path):
    os_release = tmp_path / "os-release"
    os_release.write_text(
        'NAME="Example \\"Linux\\""\nVERSION="1 \\$HOME \\`id\\` \\\\"\n',
        encoding="utf-8",
    )

    ret = cpe_grain._parse_os_release(str(os_release))

    assert ret["NAME"] == 'Example "Linux"'
    assert ret["VERSION"] == "1 $HOME `id` \\"


def test_parse_os_release_skips_comments_and_invalid_lines(tmp_path):
    os_release = tmp_path / "os-release"
    os_release.write_text(
        '# comment\n\nnot a variable\nID=sles\nVARIANT-ID="bad key"\n',
        encoding="utf-8",
    )

    ret = cpe_grain._parse_os_release(str(os_release))

    assert ret == {"NAME": "Linux", "ID": "sles", "PRETTY_NAME": "Linux"}


def test_parse_os_release_uses_first_readable_file(tmp_path):
    first = tmp_path / "etc-os-release"
    second = tmp_path / "usr-lib-os-release"
    second.write_text("ID=debian\n", encoding="utf-8")

    ret = cpe_grain._parse_os_release(str(first), str(second))

    assert ret["ID"] == "debian"


def test_parse_os_release_stops_at_first_readable_file(tmp_path):
    first = tmp_path / "etc-os-release"
    second = tmp_path / "usr-lib-os-release"
    first.write_text("ID=ubuntu\n", encoding="utf-8")
    second.write_text("ID=debian\n", encoding="utf-8")

    assert cpe_grain._parse_os_release(str(first), str(second))["ID"] == "ubuntu"


def test_parse_os_release_without_readable_files(tmp_path):
    missing = str(tmp_path / "missing")

    with pytest.raises(OSError, match=re.escape("Unable to read files " + missing)):
        cpe_grain._parse_os_release(missing)


def test_get_cpe_grain_uses_os_release():
    parse = MagicMock(return_value={"CPE_NAME": "cpe:/o:suse:sles:15:sp6"})

    with patch.object(cpe_grain, "_parse_os_release", parse):
        assert cpe_grain.get_cpe_grain({"os": "SUSE"}) == {
            "cpe": "cpe:/o:suse:sles:15:sp6"
        }

    parse.assert_called_once_with("/etc/os-release")


@pytest.mark.parametrize(
    "grains, expected",
    [
        (
            {"os": "Debian", "osrelease": "12"},
            "cpe:/o:debian:debian_linux:12",
        ),
        (
            {"os": "Raspbian", "osrelease": "11"},
            "cpe:/o:debian:debian_linux:11",
        ),
        (
            {"os": "Ubuntu", "osrelease": "24.04"},
            "cpe:/o:canonical:ubuntu_linux:24.04",
        ),
        ({"os": "Ubuntu"}, "cpe:/o:canonical:ubuntu_linux:"),
        ({"os": "AlmaLinux", "osrelease": "9.4"}, ""),
        ({}, ""),
    ],
)
def test_get_cpe_grain_derives_cpe_without_cpe_name(grains, expected):
    with patch.object(
        cpe_grain, "_parse_os_release", MagicMock(return_value={"ID": "linux"})
    ):
        assert cpe_grain.get_cpe_grain(grains) == {"cpe": expected}


def test_get_cpe_grain_ignores_empty_cpe_name():
    with patch.object(
        cpe_grain, "_parse_os_release", MagicMock(return_value={"CPE_NAME": ""})
    ):
        assert cpe_grain.get_cpe_grain({"os": "Debian", "osrelease": "12"}) == {
            "cpe": "cpe:/o:debian:debian_linux:12"
        }
