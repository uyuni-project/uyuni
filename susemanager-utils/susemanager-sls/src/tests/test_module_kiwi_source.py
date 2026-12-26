# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: Apache-2.0

"""
Unit tests for the kiwi_source execution module.
"""

# pylint: disable=redefined-outer-name,protected-access

from unittest.mock import MagicMock, call, patch

import pytest

from . import mockery

mockery.setup_environment()

# pylint: disable-next=wrong-import-position
from ..modules import kiwi_source

ROOT = "/var/lib/Kiwi/build42"
DEST = ROOT + "/source"
TMPDIR = ROOT + "/tmp.abc123"


class SaltException(Exception):
    """
    Stand-in for salt.exceptions.SaltException, which is mocked in these tests.
    """


@pytest.fixture(autouse=True)
def salt_exception():
    with patch.object(kiwi_source.salt.exceptions, "SaltException", SaltException):
        yield


@pytest.fixture
def salt_mock():
    """
    Provide the salt functions used by the module. No local directory exists
    unless a test says otherwise.
    """
    functions = {
        "file.directory_exists": MagicMock(return_value=False),
        "file.symlink": MagicMock(return_value=True),
        "state.single": MagicMock(return_value={"state_id": {"result": True}}),
        "temp.dir": MagicMock(return_value=TMPDIR),
        "git.init": MagicMock(),
        "git.remote_set": MagicMock(),
        "git.fetch": MagicMock(),
        "git.checkout": MagicMock(),
    }
    with patch.object(kiwi_source, "__salt__", functions, create=True), patch(
        "os.path.isdir", MagicMock(return_value=False)
    ):
        yield functions


@pytest.mark.parametrize(
    "source",
    [
        "http://example.com/repo.git",
        "https://github.com/uyuni-project/kiwi-images",
        "git://example.com/repo.git",
        "github.com/uyuni-project/kiwi-images",
        "git@github.com:uyuni-project/kiwi-images.git",
    ],
)
def test_is_git(source):
    assert kiwi_source._isGit(source)


@pytest.mark.parametrize(
    "source", ["/srv/kiwi/source", "ftp://example.com/repo.git", "gitlab.com/repo"]
)
def test_is_not_git(source):
    assert not kiwi_source._isGit(source)


@pytest.mark.parametrize(
    "source",
    [
        "http://example.com/image.tar.gz",
        "https://example.com/image.tar.xz",
        "https://example.com/image.tar.bz2",
        "https://example.com/image.tgz",
        "https://example.com/image.tar",
    ],
)
def test_is_tarball(source):
    assert kiwi_source._isTarball(source)


@pytest.mark.parametrize(
    "source",
    [
        "ftp://example.com/image.tar.gz",
        "/srv/kiwi/image.tar.gz",
        "https://example.com/image.zip",
        "https://example.com/repo.git",
    ],
)
def test_is_not_tarball(source):
    assert not kiwi_source._isTarball(source)


def test_prepare_dest_dir_rejects_existing_directory():
    with patch("os.path.isdir", MagicMock(return_value=True)):
        with pytest.raises(SaltException, match="exists before sources"):
            kiwi_source._prepareDestDir(DEST)


def test_prepare_source_local_directory(salt_mock):
    salt_mock["file.directory_exists"].return_value = True

    assert kiwi_source.prepare_source("/srv/kiwi/source", ROOT) == DEST

    salt_mock["file.symlink"].assert_called_once_with("/srv/kiwi/source", DEST)
    salt_mock["state.single"].assert_not_called()
    salt_mock["git.init"].assert_not_called()


def test_prepare_source_tarball(salt_mock):
    source = "https://example.com/images/kiwi.tar.gz"

    assert kiwi_source.prepare_source(source, ROOT) == DEST

    assert salt_mock["state.single"].call_args_list == [
        call(
            "file.managed",
            DEST + "/kiwi.tar.gz",
            source=source,
            makedirs=True,
            skip_verify=True,
        ),
        call(
            "archive.extracted",
            name=DEST,
            source=DEST + "/kiwi.tar.gz",
            skip_verify=True,
            overwrite=True,
        ),
    ]


def test_prepare_source_tarball_download_failure(salt_mock):
    salt_mock["state.single"].return_value = {
        "file_|-managed": {"result": False, "comment": "404 Not Found"}
    }

    with pytest.raises(SaltException, match="404 Not Found"):
        kiwi_source.prepare_source("https://example.com/kiwi.tar.gz", ROOT)

    assert salt_mock["state.single"].call_count == 1


def test_prepare_source_tarball_extract_failure(salt_mock):
    salt_mock["state.single"].side_effect = [
        {"file_|-managed": {"result": True, "comment": ""}},
        {"archive_|-extracted": {"result": False, "comment": "Not an archive"}},
    ]

    with pytest.raises(SaltException, match="Not an archive"):
        kiwi_source.prepare_source("https://example.com/kiwi.tar.gz", ROOT)


@pytest.mark.parametrize(
    "source, url, rev",
    [
        (
            "https://github.com/uyuni-project/kiwi-images",
            "https://github.com/uyuni-project/kiwi-images",
            "master",
        ),
        (
            "https://github.com/uyuni-project/kiwi-images#",
            "https://github.com/uyuni-project/kiwi-images",
            "master",
        ),
        (
            "https://github.com/uyuni-project/kiwi-images#v1.2",
            "https://github.com/uyuni-project/kiwi-images",
            "v1.2",
        ),
        (
            "git@github.com:uyuni-project/kiwi-images.git#main",
            "git@github.com:uyuni-project/kiwi-images.git",
            "main",
        ),
    ],
)
def test_prepare_source_git(salt_mock, source, url, rev):
    assert kiwi_source.prepare_source(source, ROOT) == DEST

    salt_mock["temp.dir"].assert_called_once_with(parent=ROOT)
    salt_mock["git.init"].assert_called_once_with(TMPDIR)
    salt_mock["git.remote_set"].assert_called_once_with(TMPDIR, url)
    salt_mock["git.fetch"].assert_called_once_with(TMPDIR)
    salt_mock["git.checkout"].assert_called_once_with(TMPDIR, rev=rev)
    salt_mock["file.symlink"].assert_called_once_with(TMPDIR, DEST)


def test_prepare_source_git_subdirectory(salt_mock):
    salt_mock["file.directory_exists"].side_effect = lambda path: path == (
        TMPDIR + "/images/jeos"
    )

    source = "https://github.com/uyuni-project/kiwi-images#release:images/jeos"
    assert kiwi_source.prepare_source(source, ROOT) == DEST

    salt_mock["git.checkout"].assert_called_once_with(TMPDIR, rev="release")
    salt_mock["file.symlink"].assert_called_once_with(TMPDIR + "/images/jeos", DEST)


def test_prepare_source_git_default_revision_with_subdirectory(salt_mock):
    salt_mock["file.directory_exists"].side_effect = lambda path: path == (
        TMPDIR + "/images"
    )

    source = "https://github.com/uyuni-project/kiwi-images#:images"
    assert kiwi_source.prepare_source(source, ROOT) == DEST

    salt_mock["git.checkout"].assert_called_once_with(TMPDIR, rev="master")


def test_prepare_source_git_missing_subdirectory(salt_mock):
    source = "https://github.com/uyuni-project/kiwi-images#main:missing"

    with pytest.raises(SaltException, match="missing"):
        kiwi_source.prepare_source(source, ROOT)

    salt_mock["file.symlink"].assert_not_called()


def test_prepare_source_existing_destination(salt_mock):
    with patch("os.path.isdir", MagicMock(return_value=True)):
        with pytest.raises(SaltException, match="exists before sources"):
            kiwi_source.prepare_source("https://github.com/uyuni-project/repo", ROOT)

    salt_mock["git.init"].assert_not_called()


def test_prepare_source_prefers_local_directory(salt_mock):
    salt_mock["file.directory_exists"].return_value = True

    kiwi_source.prepare_source("https://example.com/image.tar.gz", ROOT)

    salt_mock["file.symlink"].assert_called_once_with(
        "https://example.com/image.tar.gz", DEST
    )
    salt_mock["state.single"].assert_not_called()


def test_prepare_source_unknown_format(salt_mock):
    with pytest.raises(SaltException, match='Unknown source format "ftp://host/x"'):
        kiwi_source.prepare_source("ftp://host/x", ROOT)

    salt_mock["file.symlink"].assert_not_called()
