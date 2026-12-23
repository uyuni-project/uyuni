# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: GPL-2.0-only
"""
Py-test based unit tests for satellite_tools/repo_plugins/deb_src
"""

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


STANZA = """Package: hello
Version: 1:2.10-3
Architecture: amd64
Filename: pool/main/h/hello/hello_2.10-3_amd64.deb
SHA256: 60a94a59
Description: example package
 Package: not-a-field
"""


@pytest.mark.parametrize(
    "stanza",
    [
        pytest.param(STANZA, id="single-space"),
        pytest.param(STANZA.replace(": ", ":\t"), id="tab"),
        pytest.param(STANZA.replace(": ", ":"), id="no-space"),
        pytest.param(
            STANZA.replace("Package:", "package:").replace("Version:", "version:"),
            id="lowercase-name",
        ),
    ],
)
def test_get_package_list_accepts_valid_field_formatting(tmp_path, stanza):
    """
    Field names are case-insensitive and the whitespace after the colon is
    optional, so every variant must give the same package.
    """
    index = tmp_path / "Packages"
    index.write_text(stanza, encoding="utf-8")
    repo = DebRepo("http://dummy/debian/", str(tmp_path), str(tmp_path))
    with patch.object(repo, "_download", return_value=str(index)):
        packages = repo.get_package_list()

    assert len(packages) == 1
    pkg = packages[0]
    assert pkg.name == "hello"
    assert (pkg.epoch, pkg.version, pkg.release) == ("1", "2.10", "3")
    assert pkg.arch == "amd64-deb"
    assert pkg.relativepath == "pool/main/h/hello/hello_2.10-3_amd64.deb"
    assert (pkg.checksum_type, pkg.checksum) == ("sha256", "60a94a59")
