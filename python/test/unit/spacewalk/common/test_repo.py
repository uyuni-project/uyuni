# SPDX-FileCopyrightText: Red Hat, Inc.
# SPDX-FileCopyrightText: SUSE LLC
#
# SPDX-License-Identifier: GPL-2.0-only

# coding: utf-8
"""
Py-test based unit tests for common/repo
"""

from unittest.mock import MagicMock, patch
from spacewalk.common.repo import DpkgRepo, GeneralRepoException, SPACEWALK_GPG_KEYRING
from spacewalk.common import gpgverify
import http
import pytest
import lzma
import zlib


class FakeRequests:
    """
    Fake requests object.
    """

    class FakeResponse:
        """
        Fake request's response struct
        """

    def close(self):
        """
        Close request. Does nothing actually.

        :return:
        """

    def conf(self, **kwargs):
        """
        Configure response for the test purposes.

        :param kwargs:
        :return:
        """
        for kkw, vkw in kwargs.items():
            setattr(self, kkw, vkw)

        return self


def mock_release_index(self):
    """
    Set flat to True.

    :param self:
    :return:
    """
    # pylint: disable-next=protected-access
    self._flat = True


class TestCommonRepo:
    """
    Test suite for common/repo.
    """

    @patch(
        "spacewalk.common.repo.DpkgRepo.get_pkg_index_raw",
        MagicMock(return_value=("Packages.gz", b"\x00")),
    )
    @patch("spacewalk.common.repo.DpkgRepo.is_flat", MagicMock(return_value=False))
    def test_verify_packages_index(self):
        """
        Test verify_packages_index method.

        :return:
        """
        gri = DpkgRepo.ReleaseEntry(size=999, uri="restricted/binary-amd64")
        gri.checksum.md5 = "93b885adfe0da089cdf634904fd59f71"
        gri.checksum.sha1 = "5ba93c9db0cff93f52b521d7420e43f6eda2784f"
        gri.checksum.sha256 = (
            "6e340b9cffb37a989ca544e6bb780a2c78901d3fb33738768511a30617afa01d"
        )

        release_index = MagicMock()
        release_index().get = MagicMock(return_value=gri)
        with patch("spacewalk.common.repo.DpkgRepo.get_release_index", release_index):
            repo = DpkgRepo(
                "http://mygreathost.com/ubuntu/dists/bionic/restricted/binary-amd64/"
            )
            assert repo.verify_packages_index()

    @patch(
        "spacewalk.common.repo.DpkgRepo.get_pkg_index_raw",
        MagicMock(return_value=("Packages.gz", b"\x00")),
    )
    @patch("spacewalk.common.repo.DpkgRepo.is_flat", MagicMock(return_value=False))
    def test_verify_local_packages_index(self):
        """
        Test verify_packages_index method.

        :return:
        """
        gri = DpkgRepo.ReleaseEntry(size=999, uri="restricted/binary-amd64")
        gri.checksum.md5 = "93b885adfe0da089cdf634904fd59f71"
        gri.checksum.sha1 = "5ba93c9db0cff93f52b521d7420e43f6eda2784f"
        gri.checksum.sha256 = (
            "6e340b9cffb37a989ca544e6bb780a2c78901d3fb33738768511a30617afa01d"
        )

        release_index = MagicMock()
        release_index().get = MagicMock(return_value=gri)
        with patch("spacewalk.common.repo.DpkgRepo.get_release_index", release_index):
            repo = DpkgRepo("file:///ubuntu/dists/bionic/restricted/binary-amd64/")
            assert repo.verify_packages_index()

    @patch(
        "spacewalk.common.repo.DpkgRepo.get_pkg_index_raw",
        MagicMock(return_value=("Packages.gz", b"\x00")),
    )
    def test_verify_packages_index_component_with_slash(self):
        """
        Test verify_packages_index method with a component containing a slash.

        :return:
        """
        release = FakeRequests().conf(
            status_code=http.HTTPStatus.OK,
            content=b"6e340b9cffb37a989ca544e6bb780a2c78901d3fb33738768511a30617afa01d"
            b" 1 stable/v18/binary-amd64/Packages.gz",
            url="http://mygreathost.com/ubuntu/dists/noble/InRelease",
        )
        with patch(
            "spacewalk.common.repo.requests.get", MagicMock(return_value=release)
        ) as get:
            repo = DpkgRepo(
                "http://mygreathost.com/ubuntu/dists/noble/stable/v18/binary-amd64/",
                gpg_verify=False,
            )
            assert repo.verify_packages_index()
            get.assert_called_once_with(
                "http://mygreathost.com/ubuntu/dists/noble/InRelease",
                proxies=None,
                timeout=None,
            )

    @patch(
        "spacewalk.common.repo.DpkgRepo.get_pkg_index_raw",
        MagicMock(return_value=("Packages.gz", b"\x00")),
    )
    @patch("spacewalk.common.repo.DpkgRepo.is_flat", MagicMock(return_value=False))
    def test_verify_packages_index_missing_some_checksums(self):
        """
        Test verify_packages_index method when only sha256 checksum is available.

        :return:
        """
        gri = DpkgRepo.ReleaseEntry(size=999, uri="restricted/binary-amd64")
        gri.checksum.md5 = ""
        gri.checksum.sha1 = ""
        gri.checksum.sha256 = (
            "6e340b9cffb37a989ca544e6bb780a2c78901d3fb33738768511a30617afa01d"
        )

        release_index = MagicMock()
        release_index().get = MagicMock(return_value=gri)
        with patch("spacewalk.common.repo.DpkgRepo.get_release_index", release_index):
            repo = DpkgRepo(
                "http://mygreathost.com/ubuntu/dists/bionic/restricted/binary-amd64/"
            )
            assert repo.verify_packages_index()

    @patch(
        "spacewalk.common.repo.DpkgRepo.get_pkg_index_raw",
        MagicMock(return_value=("Packages.gz", b"\x00")),
    )
    @patch("spacewalk.common.repo.DpkgRepo.is_flat", MagicMock(return_value=False))
    def test_verify_packages_local_index_missing_some_checksums(self):
        """
        Test verify_packages_index method when only sha256 checksum is available.

        :return:
        """
        gri = DpkgRepo.ReleaseEntry(size=999, uri="restricted/binary-amd64")
        gri.checksum.md5 = ""
        gri.checksum.sha1 = ""
        gri.checksum.sha256 = (
            "6e340b9cffb37a989ca544e6bb780a2c78901d3fb33738768511a30617afa01d"
        )

        release_index = MagicMock()
        release_index().get = MagicMock(return_value=gri)
        with patch("spacewalk.common.repo.DpkgRepo.get_release_index", release_index):
            repo = DpkgRepo("file://ubuntu/dists/bionic/restricted/binary-amd64/")
            assert repo.verify_packages_index()

    @patch("spacewalk.common.repo.DpkgRepo.get_release_index", mock_release_index)
    def test_is_flat(self):
        """
        Return True or (False) if repo has flat (or not) format.

        :return:
        """
        assert DpkgRepo("http://dummy").is_flat()

    @patch("spacewalk.common.repo.DpkgRepo.get_release_index", mock_release_index)
    def test_is_flat_local_file(self):
        """
        Return True or (False) if repo has flat (or not) format.

        :return:
        """
        assert DpkgRepo("file://dummy").is_flat()

    def test_get_parent_url_no_subpath_default(self):
        """
        Return parent URL without adding subpath and default params.

        :return:
        """
        url = "http://mygreathost.com/ubuntu/dists/bionic/restricted/binary-amd64/"
        assert (
            # pylint: disable-next=protected-access
            DpkgRepo._get_parent_url(url)
            == "http://mygreathost.com/ubuntu/dists/bionic/restricted/"
        )

    def test_get_parent_url_no_subpath_with_depth(self):
        """
        Return parent URL without adding subpath with depth.

        :return:
        """
        url = "http://mygreathost.com/ubuntu/dists/bionic/restricted/binary-amd64/"
        assert (
            # pylint: disable-next=protected-access
            DpkgRepo._get_parent_url(url, depth=0)
            == "http://mygreathost.com/ubuntu/dists/bionic/restricted/binary-amd64/"
        )
        assert (
            # pylint: disable-next=protected-access
            DpkgRepo._get_parent_url(url, depth=2)
            == "http://mygreathost.com/ubuntu/dists/bionic/"
        )
        assert (
            # pylint: disable-next=protected-access
            DpkgRepo._get_parent_url(url, depth=3)
            == "http://mygreathost.com/ubuntu/dists/"
        )
        assert (
            # pylint: disable-next=protected-access
            DpkgRepo._get_parent_url(url, depth=4)
            == "http://mygreathost.com/ubuntu/"
        )
        # pylint: disable-next=protected-access
        assert DpkgRepo._get_parent_url(url, depth=5) == "http://mygreathost.com/"
        # pylint: disable-next=protected-access
        assert DpkgRepo._get_parent_url(url, depth=6) == "http://mygreathost.com/"
        # pylint: disable-next=protected-access
        assert DpkgRepo._get_parent_url(url, depth=7) == "http://mygreathost.com/"

    @patch(
        "spacewalk.common.repo.requests.get",
        MagicMock(
            return_value=FakeRequests().conf(
                status_code=http.HTTPStatus.NOT_FOUND, content=b"", url=""
            )
        ),
    )
    @patch(
        "spacewalk.common.repo.DpkgRepo._parse_release_index",
        MagicMock(return_value="Plasma conduit overflow"),
    )
    def test_get_release_index_flat(self):
        """
        Get release index file contents, flat.

        :return:
        """
        repo = DpkgRepo("http://dummy/url")
        assert repo.get_release_index() == "Plasma conduit overflow"
        assert repo.is_flat()

    @patch(
        "spacewalk.common.repo.requests.get",
        MagicMock(
            return_value=FakeRequests().conf(
                status_code=http.HTTPStatus.OK, content=b"", url=""
            )
        ),
    )
    @patch(
        "spacewalk.common.repo.DpkgRepo._parse_release_index",
        MagicMock(return_value="Plasma conduit overflow"),
    )
    def test_get_release_index_standard(self):
        """
        Get release index file contents, standard and skip GPG verification.

        :return:
        """
        repo = DpkgRepo("http://dummy/url", gpg_verify=False)
        with patch(
            "spacewalk.common.repo.DpkgRepo._has_valid_gpg_signature", MagicMock()
        ) as gpg_check:
            assert repo.get_release_index() == "Plasma conduit overflow"
            assert not repo.is_flat()
            assert not gpg_check.called

    @patch(
        "spacewalk.common.repo.requests.get",
        MagicMock(
            return_value=FakeRequests().conf(
                status_code=http.HTTPStatus.NO_CONTENT, content=b"", url=""
            )
        ),
    )
    @patch(
        "spacewalk.common.repo.DpkgRepo._parse_release_index",
        MagicMock(return_value="Plasma conduit overflow"),
    )
    def test_get_release_index_exception(self):
        """
        Get release index file contents, other than flat or standard error code.

        :return:
        """
        repo = DpkgRepo("http://dummy/url")

        with pytest.raises(GeneralRepoException) as exc:
            assert repo.get_release_index()
        assert str(exc.value) == "HTTP error 204 occurred while connecting to the URL"

    @pytest.mark.parametrize(
        "verify_file_return,expected",
        [
            (
                (
                    True,
                    [
                        gpgverify.Signature(
                            keyid="0E98404D386FA1D9",
                            fingerprint="A7236886F3CCCAAD148A27F80E98404D386FA1D9",
                            status="ERROR",
                            username="",
                        ),
                        gpgverify.Signature(
                            keyid="6ED0E7B82643E131",
                            fingerprint="B8B80B5B623EAB6AD8775C45B7C5D7D6350947F8",
                            status="GOOD",
                            username="Debian Archive Automatic Signing Key (12/bookworm) <ftpmaster@debian.org>",
                        ),
                    ],
                ),
                True,
            ),
            (
                (
                    False,
                    [
                        gpgverify.Signature(
                            keyid="0E98404D386FA1D9",
                            fingerprint="A7236886F3CCCAAD148A27F80E98404D386FA1D9",
                            status="ERROR",
                            username="",
                        )
                    ],
                ),
                False,
            ),
        ],
    )
    # pylint: disable-next=invalid-name
    def test_has_valid_gpg_signature_call_InRelease(self, verify_file_return, expected):
        """
        Test _has_valid_gpg_signature call with an embedded GPG signature (InRelease).

        :return:
        """
        repo = DpkgRepo("http://dummy/url/InRelease")
        response = FakeRequests().conf(
            content=b"dummy content",
            url="http://dummy/url/InRelease",
        )
        verify_file_mock = MagicMock(return_value=verify_file_return)
        with patch("spacewalk.common.gpgverify.verify_file", verify_file_mock):
            # pylint: disable-next=protected-access
            assert repo._has_valid_gpg_signature(response.url, response) == expected
            # In newer Python versions, one can use call_args.kwargs but not in 3.6
            _, kwargs = verify_file_mock.call_args
            assert kwargs["signed_file"]
            assert not kwargs.get("detached_signature_file")
            assert kwargs["keyring"] == SPACEWALK_GPG_KEYRING

    @patch(
        "spacewalk.common.repo.requests.get",
        MagicMock(
            return_value=FakeRequests().conf(
                status_code=http.HTTPStatus.OK, content=b"", url=""
            )
        ),
    )
    @patch("spacewalk.common.repo.tempfile.NamedTemporaryFile", MagicMock())
    @patch(
        "spacewalk.common.repo.requests.get",
        MagicMock(
            return_value=FakeRequests().conf(
                status_code=http.HTTPStatus.OK, content=b"", url=""
            )
        ),
    )
    @pytest.mark.parametrize(
        "verify_file_return,expected",
        [
            (
                (
                    True,
                    [
                        gpgverify.Signature(
                            keyid="0E98404D386FA1D9",
                            fingerprint="A7236886F3CCCAAD148A27F80E98404D386FA1D9",
                            status="ERROR",
                            username="",
                        ),
                        gpgverify.Signature(
                            keyid="6ED0E7B82643E131",
                            fingerprint="B8B80B5B623EAB6AD8775C45B7C5D7D6350947F8",
                            status="GOOD",
                            username="Debian Archive Automatic Signing Key (12/bookworm) <ftpmaster@debian.org>",
                        ),
                    ],
                ),
                True,
            ),
            (
                (
                    False,
                    [
                        gpgverify.Signature(
                            keyid="0E98404D386FA1D9",
                            fingerprint="A7236886F3CCCAAD148A27F80E98404D386FA1D9",
                            status="ERROR",
                            username="",
                        )
                    ],
                ),
                False,
            ),
        ],
    )
    # pylint: disable-next=invalid-name
    def test_has_valid_gpg_signature_call_Release(self, verify_file_return, expected):
        """
        Test _has_valid_gpg_signature call with a detached GPG signature (Release + Release.gpg).

            :return:
        """

        repo = DpkgRepo("http://dummy/url/Release")
        response = FakeRequests().conf(
            content=b"dummy content",
            url="http://dummy/url/Release",
        )
        verify_file_mock = MagicMock(return_value=verify_file_return)
        with patch("spacewalk.common.gpgverify.verify_file", verify_file_mock):
            # pylint: disable-next=protected-access
            assert repo._has_valid_gpg_signature(response.url, response) == expected
            # In newer Python versions, one can use call_args.kwargs but not in 3.6
            _, kwargs = verify_file_mock.call_args
            assert kwargs["signed_file"]
            assert kwargs["detached_signature_file"]
            assert kwargs["keyring"] == SPACEWALK_GPG_KEYRING

    def test_parse_release_index(self):
        """
        Parse release index.

        :return:
        """
        release = """
Irrelevant data
9f067fc9044265ff132cefef4f741ede     999 one/Release.gz
ee27992a1c0154454601fd8e5a808256    1298 two/Release.gz
some more irrelevant data here
c373e78514584fc3a6b3505aa0ce1525b83e4ceb     999 one/Release.gz
70d7c8225fb5b6ee67ba089681425c5b712e0b19    1298 two/Release.gz
something in between
ef73ea0cc071ad4a13fb52717f99b1951bb41bc2198d2307b30cc0edfb3aed03     999 one/Release.gz
4843bbb823a63f3bde6104ceecc86daebf8b84efd4f6fb1373138b4589a84803    1298 two/Release.gz
Some more irrelevant data
"""
        repo = DpkgRepo("http://dummy/url")
        # pylint: disable-next=protected-access
        parsed = repo._parse_release_index(release)

        assert len(parsed) == 2
        assert "one/Release.gz" in parsed
        assert "two/Release.gz" in parsed

        assert (
            parsed["one/Release.gz"].checksum.md5 == "9f067fc9044265ff132cefef4f741ede"
        )
        assert (
            parsed["one/Release.gz"].checksum.sha1
            == "c373e78514584fc3a6b3505aa0ce1525b83e4ceb"
        )
        assert (
            parsed["one/Release.gz"].checksum.sha256
            == "ef73ea0cc071ad4a13fb52717f99b1951bb41bc2198d2307b30cc0edfb3aed03"
        )
        assert parsed["one/Release.gz"].size == 999

        assert (
            parsed["two/Release.gz"].checksum.md5 == "ee27992a1c0154454601fd8e5a808256"
        )
        assert (
            parsed["two/Release.gz"].checksum.sha1
            == "70d7c8225fb5b6ee67ba089681425c5b712e0b19"
        )
        assert (
            parsed["two/Release.gz"].checksum.sha256
            == "4843bbb823a63f3bde6104ceecc86daebf8b84efd4f6fb1373138b4589a84803"
        )
        assert parsed["two/Release.gz"].size == 1298

    @patch(
        "spacewalk.common.repo.DpkgRepo.get_pkg_index_raw",
        MagicMock(return_value=("Packages.gz", "content")),
    )
    def test_decompress_pkg_index_gz(self):
        """
        Test decompression for Packages.gz file.

        :return:
        """
        data = b"\xd0\xbc\xd0\xb0\xd0\xba\xd0\xb0\xd1\x80\xd0\xbe\xd0\xbd\xd0\xb8"
        zdcmp = MagicMock(return_value=data)
        xdcmp = MagicMock(return_value=data)
        # pylint: disable-next=unused-variable
        with patch("spacewalk.common.repo.zlib.decompress", zdcmp) as m_zlib, patch(
            "spacewalk.common.repo.lzma.decompress",
            xdcmp,
            # pylint: disable-next=unused-variable
        ) as m_lzma:
            out = DpkgRepo("http://dummy_url").decompress_pkg_index()

        assert not xdcmp.called
        assert zdcmp.called
        assert out == "макарони"

    @patch(
        "spacewalk.common.repo.DpkgRepo.get_pkg_index_raw",
        MagicMock(return_value=("Packages.xz", "content")),
    )
    def test_decompress_pkg_index_xz(self):
        """
        Test decompression for Packages.xz file.

        :return:
        """
        data = b"\xd0\xbc\xd0\xb0\xd0\xba\xd0\xb0\xd1\x80\xd0\xbe\xd0\xbd\xd0\xb8"
        zdcmp = MagicMock(return_value=data)
        xdcmp = MagicMock(return_value=data)
        # pylint: disable-next=unused-variable
        with patch("spacewalk.common.repo.zlib.decompress", zdcmp) as m_zlib, patch(
            "spacewalk.common.repo.lzma.decompress",
            xdcmp,
            # pylint: disable-next=unused-variable
        ) as m_lzma:
            out = DpkgRepo("http://dummy_url").decompress_pkg_index()

        assert not zdcmp.called
        assert xdcmp.called
        assert out == "макарони"

    @patch(
        "spacewalk.common.repo.DpkgRepo.get_pkg_index_raw",
        MagicMock(return_value=("Packages.gz", "content")),
    )
    def test_decompress_pkg_index_gz_general_failure(self):
        """
        Test decompression for Packages.gz file general failure handling.

        :return:
        """
        zdcmp = MagicMock(
            side_effect=GeneralRepoException("Too many symlinks found in binary data")
        )
        xdcmp = MagicMock(side_effect=GeneralRepoException(""))
        # pylint: disable-next=unused-variable
        with patch("spacewalk.common.repo.zlib.decompress", zdcmp) as m_zlib, patch(
            "spacewalk.common.repo.lzma.decompress",
            xdcmp,
            # pylint: disable-next=unused-variable
        ) as m_lzma:
            with pytest.raises(GeneralRepoException) as exc:
                DpkgRepo("http://dummy_url").decompress_pkg_index()

        assert not xdcmp.called
        assert zdcmp.called

        err = str(exc.value)
        assert err.startswith(
            "Unhandled exception during decompressing of pkg index 'Packages.gz':"
        )
        assert "symlinks" in err

    @patch(
        "spacewalk.common.repo.DpkgRepo.get_pkg_index_raw",
        MagicMock(return_value=("Packages.xz", "content")),
    )
    def test_decompress_pkg_index_xz_general_failure(self):
        """
        Test decompression for Packages.xz file general failure handling.

        :return:
        """
        zdcmp = MagicMock(side_effect=GeneralRepoException(""))
        xdcmp = MagicMock(
            side_effect=GeneralRepoException("Software design limitation")
        )
        # pylint: disable-next=unused-variable
        with patch("spacewalk.common.repo.zlib.decompress", zdcmp) as m_zlib, patch(
            "spacewalk.common.repo.lzma.decompress",
            xdcmp,
            # pylint: disable-next=unused-variable
        ) as m_lzma:
            with pytest.raises(GeneralRepoException) as exc:
                DpkgRepo("http://dummy_url").decompress_pkg_index()

        assert not zdcmp.called
        assert xdcmp.called

        err = str(exc.value)
        assert err.startswith(
            "Unhandled exception during decompressing of pkg index 'Packages.xz':"
        )
        assert "Software" in err

    @patch(
        "spacewalk.common.repo.DpkgRepo.get_pkg_index_raw",
        MagicMock(return_value=("Packages.xz", "content")),
    )
    def test_decompress_pkg_index_xz_failure(self):
        """
        Test decompression for Packages.xz file failure handling.

        :return:
        """
        zdcmp = MagicMock(side_effect=zlib.error(""))
        xdcmp = MagicMock(
            side_effect=lzma.LZMAError("/dev/null is busy while upgrading")
        )
        # pylint: disable-next=unused-variable
        with patch("spacewalk.common.repo.zlib.decompress", zdcmp) as m_zlib, patch(
            "spacewalk.common.repo.lzma.decompress",
            xdcmp,
            # pylint: disable-next=unused-variable
        ) as m_lzma:
            with pytest.raises(GeneralRepoException) as exc:
                DpkgRepo("http://dummy_url").decompress_pkg_index()

        assert not zdcmp.called
        assert xdcmp.called
        # exc.value is the exception object. The code uses
        # raise GeneralRepoException from exc
        # this `from exc` sets the original exception as the
        # __cause__ of the GeneralRepoException
        assert "/dev/null" in str(exc.value.__cause__)

    @patch(
        "spacewalk.common.repo.DpkgRepo.get_pkg_index_raw",
        MagicMock(return_value=("Packages.gz", "content")),
    )
    def test_decompress_pkg_index_gz_failure(self):
        """
        Test decompression for Packages.gz file failure handling.

        :return:
        """
        zdcmp = MagicMock(side_effect=zlib.error("Firewall currently too hot"))
        xdcmp = MagicMock(side_effect=lzma.LZMAError(""))
        # pylint: disable-next=unused-variable
        with patch("spacewalk.common.repo.zlib.decompress", zdcmp) as m_zlib, patch(
            "spacewalk.common.repo.lzma.decompress",
            xdcmp,
            # pylint: disable-next=unused-variable
        ) as m_lzma:
            with pytest.raises(GeneralRepoException) as exc:
                DpkgRepo("http://dummy_url").decompress_pkg_index()

        assert not xdcmp.called
        assert zdcmp.called
        # exc.value is the exception object. The code uses
        # raise GeneralRepoException from exc
        # this `from exc` sets the original exception as the
        # __cause__ of the GeneralRepoException
        assert "hot" in str(exc.value.__cause__)

    def test_get_pkg_index_raw_falls_back_to_next_format(self):
        """
        Test that the next index format is fetched when the previous one is missing.

        :return:
        """
        responses = [
            FakeRequests().conf(status_code=http.HTTPStatus.NOT_FOUND, content=b""),
            FakeRequests().conf(status_code=http.HTTPStatus.OK, content=b"xz-data"),
        ]
        with patch("spacewalk.common.repo.requests.get", side_effect=responses):
            assert DpkgRepo("http://dummy/url").get_pkg_index_raw() == (
                DpkgRepo.PKG_XZ,
                b"xz-data",
            )

    @pytest.mark.parametrize(
        "status_code",
        [http.HTTPStatus.NOT_FOUND, http.HTTPStatus.SERVICE_UNAVAILABLE],
    )
    def test_get_pkg_index_raw_no_index_found(self, status_code):
        """
        Test that an unavailable package index raises instead of looking like an empty repo.

        :return:
        """
        response = FakeRequests().conf(status_code=status_code, content=b"")
        with patch(
            "spacewalk.common.repo.requests.get", return_value=response
        ) as get_mock:
            with pytest.raises(GeneralRepoException) as exc:
                DpkgRepo("http://dummy/url").get_pkg_index_raw()

        assert get_mock.call_count == 3
        assert f"HTTP {int(status_code)}" in str(exc.value)

    def test_get_local_pkg_index_raw_no_index_found(self, tmp_path):
        """
        Test that a missing local package index raises instead of looking like an empty repo.

        :return:
        """
        with pytest.raises(GeneralRepoException) as exc:
            DpkgRepo(f"file://{tmp_path}/").get_pkg_index_raw()

        assert "file not found" in str(exc.value)

    def test_verify_packages_index_no_index_found(self):
        """
        Test that verification fails when the package index cannot be fetched.

        :return:
        """
        response = FakeRequests().conf(
            status_code=http.HTTPStatus.SERVICE_UNAVAILABLE, content=b""
        )
        with patch("spacewalk.common.repo.requests.get", return_value=response):
            with pytest.raises(GeneralRepoException):
                DpkgRepo("http://dummy/url").verify_packages_index()

    def test_append_index_file_to_url(self):
        """
        Test append index files to the given url.
        :return:
        """
        url = "https://domainname.ext/PATH/Updates/Distro/version/arch/update/?very_long_auth_token"
        dpr = DpkgRepo(url)

        assert (
            dpr.append_index_file(DpkgRepo.PKG_GZ)
            == "https://domainname.ext/PATH/Updates/Distro/version/arch/update/Packages.gz?very_long_auth_token"
        )

        assert (
            dpr.append_index_file(DpkgRepo.PKG_XZ)
            == "https://domainname.ext/PATH/Updates/Distro/version/arch/update/Packages.xz?very_long_auth_token"
        )

    def test_append_index_file_to_url_no_difference(self):
        """
        Test append index files to the given url, but no changes has to be applied
        :return:
        """
        url = "https://domainname.ext/PATH/Updates/Distro/version/arch/update/Packages.gz?very_long_auth_token"
        assert url == DpkgRepo(url).append_index_file(DpkgRepo.PKG_GZ)

    def test_append_index_file_to_url_exception(self):
        """
        Test append index files to the given url, but exception happens due to unsupported URL
        :return:
        """
        url = "https://domainname.ext/PATH/Updates/Distro/version/arch/Packages.gz/update?very_long_auth_token"
        with pytest.raises(GeneralRepoException) as exc:
            DpkgRepo(url).append_index_file(DpkgRepo.PKG_GZ)

        assert str(exc.value) == "URL includes 'Packages.gz' at the wrong place."
