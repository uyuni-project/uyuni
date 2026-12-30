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
