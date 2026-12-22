# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: GPL-2.0-only
"""
Py-test based unit tests for satellite_tools/repo_plugins/deb_src
"""

import io

from unittest.mock import MagicMock, patch

import pytest

from spacewalk.common.repo import GeneralRepoException
from spacewalk.satellite_tools.repo_plugins.deb_src import DebRepo


def test_get_package_list_raises_when_index_download_fails(tmp_path):
    """
    An unavailable package index must not look like an empty repository,
    otherwise strict reposync unlinks all packages from the channel.
    """
    repo = DebRepo(
        "http://dummy/debian/dists/trixie/main/binary-amd64/",
        str(tmp_path),
        str(tmp_path),
    )
    download = MagicMock(return_value="")
    with patch.object(repo, "_download", download):
        with pytest.raises(GeneralRepoException) as exc:
            repo.get_package_list()

    assert download.call_count == 3
    assert "Download of package list failed" in str(exc.value)

def _packages_index(stanzas):
    return "\n\n".join(stanzas) + "\n"


def _get_package_list(tmp_path, index):
    repo = DebRepo(
        "http://dummy/debian/dists/trixie/main/binary-amd64/",
        str(tmp_path),
        str(tmp_path),
    )
    download = MagicMock(return_value=str(tmp_path / "Packages"))
    decompress = MagicMock(return_value=io.StringIO(index))
    with patch.object(repo, "_download", download), patch(
        "spacewalk.satellite_tools.repo_plugins.deb_src.fileutils.decompress_open",
        decompress,
    ):
        return repo.get_package_list()


def test_get_package_list_accepts_tab_after_the_colon(tmp_path):
    """
    Debian Policy 5.1 allows horizontal whitespace between a field name and its
    value, so "Version:\t2.680" must be imported like "Version: 2.680".
    """
    index = _packages_index(
        [
            "Package: webmin\n"
            "Version:\t2.680\n"
            "Architecture: all\n"
            "Filename: pool/main/w/webmin/webmin_2.680_all.deb\n"
            "SHA256: " + "a" * 64
        ]
    )

    packages = _get_package_list(tmp_path, index)

    assert [package.name for package in packages] == ["webmin"]
    assert packages[0].version == "2.680"


def test_get_package_list_accepts_no_space_after_the_colon(tmp_path):
    """
    "Version:1.0-2" is a valid control field, so the package must not be dropped.
    """
    index = _packages_index(
        [
            "Package: other\n"
            "Version:1.0-2\n"
            "Architecture: amd64\n"
            "Filename: pool/main/o/other/other_1.0-2_amd64.deb\n"
            "SHA256: " + "b" * 64
        ]
    )

    packages = _get_package_list(tmp_path, index)

    assert [package.name for package in packages] == ["other"]
    assert packages[0].version == "1.0"
    assert packages[0].release == "2"


def test_get_package_list_accepts_lowercase_field_names(tmp_path):
    """
    Debian Policy 5.1 makes field names case-insensitive.
    """
    index = _packages_index(
        [
            "package: third\n"
            "version: 3.4\n"
            "architecture: all\n"
            "filename: pool/main/t/third/third_3.4_all.deb\n"
            "sha256: " + "c" * 64
        ]
    )

    packages = _get_package_list(tmp_path, index)

    assert [package.name for package in packages] == ["third"]
    assert packages[0].arch == "all-deb"
    assert packages[0].relativepath == "pool/main/t/third/third_3.4_all.deb"
    assert packages[0].checksum == "c" * 64
