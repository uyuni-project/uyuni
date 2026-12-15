# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: Apache-2.0

"""
Unit tests for the proxy execution module.
"""

# pylint: disable=redefined-outer-name,protected-access

import builtins
import os

from unittest.mock import MagicMock, patch

import pytest
import yaml

from . import mockery

mockery.setup_environment()

# pylint: disable-next=wrong-import-position
from ..modules import proxy

RHN_CONF = """proxy.rhn_parent = server.example.com
traceback_mail = admin@example.com
debug = 3
"""

SQUID_CONF = """http_port 8080
cache_dir ufs /var/cache/squid 60000 16 256
"""

PXE_ENTRY = """default netboot
label netboot
  kernel POS_Image_JeOS7.x86_64-7.0.0-build24/linux
  append initrd=POS_Image_JeOS7.x86_64-7.0.0-build24/initrd panic=60 MINION_ID_PREFIX=branch1
"""

APACHE_DIRECTIVES = {
    "SSLCertificateFile": " Output: [SSLCertificateFile /etc/apache2/ssl.crt/server.crt]",
    "SSLCertificateKeyFile": " Output: [SSLCertificateKeyFile /etc/apache2/ssl.key/server.key]",
}

REQUIRED_FILES = {
    "/etc/rhn/rhn.conf": RHN_CONF,
    "/etc/pki/trust/anchors/RHN-ORG-TRUSTED-SSL-CERT": "CA CERT\n",
    "/etc/squid/squid.conf": SQUID_CONF,
    "/var/lib/spacewalk/mgrsshtunnel/.ssh/authorized_keys": "server key\n",
    "/var/lib/spacewalk/mgrsshtunnel/.ssh/id_susemanager_ssh_push": "push key\n",
    "/var/lib/spacewalk/mgrsshtunnel/.ssh/id_susemanager_ssh_push.pub": "push pub\n",
    "/etc/apache2/ssl.crt/server.crt": "SERVER CERT\n",
    "/etc/apache2/ssl.key/server.key": "SERVER KEY\n",
}


@pytest.fixture
def fake_root(tmp_path):
    """
    Redirect the absolute paths read by the module to a temporary root.
    """
    real_open = builtins.open

    def write(path, content):
        target = tmp_path / path.lstrip("/")
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(content, encoding="utf-8")

    def rooted_open(path, *args, **kwargs):
        path = str(path)
        if path.startswith("/") and not path.startswith(str(tmp_path)):
            path = str(tmp_path / path.lstrip("/"))
        return real_open(path, *args, **kwargs)

    with patch.object(proxy, "open", rooted_open, create=True):
        yield write


def _apache_output(command):
    directive = command.split()[2]
    return APACHE_DIRECTIVES[directive]


def _write_files(write, files):
    for path, content in files.items():
        write(path, content)


def _write_pxe_entry(directory, mac, content=PXE_ENTRY):
    path = directory / f"01-{mac}"
    path.write_text(content, encoding="utf-8")
    return str(path)


def test_parse_single_pxe(tmp_path):
    entry = _write_pxe_entry(tmp_path, "AA-BB-CC-DD-EE-FF")

    assert proxy._parse_single_pxe(entry) == {
        "mac": "aa:bb:cc:dd:ee:ff",
        "kernel": "POS_Image_JeOS7.x86_64-7.0.0-build24/linux",
        "probable_boot_image": "POS_Image_JeOS7-7.0.0-build24",
        "initrd": "POS_Image_JeOS7.x86_64-7.0.0-build24/initrd",
        "args": "panic=60 MINION_ID_PREFIX=branch1",
    }


def test_parse_single_pxe_rejects_file_without_mac_prefix(tmp_path):
    entry = tmp_path / "default"
    entry.write_text(PXE_ENTRY, encoding="utf-8")

    with pytest.raises(ValueError, match="Not a valid PXE entry name"):
        proxy._parse_single_pxe(str(entry))


@pytest.mark.parametrize(
    "content, message",
    [
        ("kernel linux\n", "Not a valid kernel definition"),
        ("kernel image-without-arch/linux\n", "Not a valid boot image name format"),
        ("append root=/dev/sda1\n", "Not a valid initrd definition"),
    ],
)
def test_parse_single_pxe_rejects_invalid_lines(tmp_path, content, message):
    entry = _write_pxe_entry(tmp_path, "aa-bb-cc-dd-ee-ff", content)

    with pytest.raises(ValueError, match=message):
        proxy._parse_single_pxe(entry)


def test_get_available_files_expands_globs_without_duplicates(tmp_path):
    first = _write_pxe_entry(tmp_path, "aa-bb-cc-dd-ee-01")
    second = _write_pxe_entry(tmp_path, "aa-bb-cc-dd-ee-02")

    found = proxy._get_available_files(
        [str(tmp_path / "01-*"), first, str(tmp_path / "missing-*")]
    )

    assert found == [first, second]


def test_extract_pxe_entries(tmp_path):
    first = _write_pxe_entry(tmp_path, "aa-bb-cc-dd-ee-01")
    second = _write_pxe_entry(tmp_path, "aa-bb-cc-dd-ee-02")
    outfile = tmp_path / "pxe_entries.yaml"

    with patch.dict(proxy.__salt__, {"grains.get": MagicMock(return_value=42)}):
        proxy._extract_pxe_entries([first, second], str(outfile))
        proxy.__salt__["grains.get"].assert_called_once_with("pxe:branch_id")

    data = yaml.safe_load(outfile.read_text(encoding="utf-8"))
    assert data["branch_id"] == 42
    assert [entry["mac"] for entry in data["pxe_entries"]] == [
        "aa:bb:cc:dd:ee:01",
        "aa:bb:cc:dd:ee:02",
    ]


def test_extract_pxe_entries_does_not_overwrite_existing_file(tmp_path):
    entry = _write_pxe_entry(tmp_path, "aa-bb-cc-dd-ee-01")
    outfile = tmp_path / "pxe_entries.yaml"
    outfile.write_text("existing", encoding="utf-8")

    with patch.dict(proxy.__salt__, {"grains.get": MagicMock(return_value=1)}):
        with pytest.raises(FileExistsError):
            proxy._extract_pxe_entries([entry], str(outfile))

    assert outfile.read_text(encoding="utf-8") == "existing"


def test_find_apache_cert_file(fake_root):
    fake_root("/etc/apache2/ssl.crt/server.crt", "SERVER CERT\n")
    getoutput = MagicMock(
        return_value="Some header\n" + APACHE_DIRECTIVES["SSLCertificateFile"]
    )

    with patch.object(proxy.subprocess, "getoutput", getoutput):
        assert proxy._find_apache_cert_file("SSLCertificateFile") == "SERVER CERT"

    getoutput.assert_called_once_with(
        "apache2-find-directives  -d SSLCertificateFile -v"
    )


def test_find_apache_cert_file_without_directive():
    with patch.object(proxy.subprocess, "getoutput", MagicMock(return_value="")):
        assert proxy._find_apache_cert_file("SSLCertificateFile") == ""


def test_extract_config(fake_root, tmp_path):
    _write_files(fake_root, REQUIRED_FILES)
    dest = tmp_path / "out"
    dest.mkdir()

    with patch.dict(proxy.__grains__, {"fqdn": "proxy.example.com"}), patch.object(
        proxy.subprocess, "getoutput", MagicMock(side_effect=_apache_output)
    ):
        assert proxy._extract_config(str(dest)) == ""

    config = yaml.safe_load((dest / "config.yaml").read_text(encoding="utf-8"))
    assert config == {
        "server": "server.example.com",
        "proxy_fqdn": "proxy.example.com",
        "max_cache_size_mb": 60000,
        "ca_crt": "CA CERT",
        "email": "admin@example.com",
        "log_level": "3",
    }
    httpd = yaml.safe_load((dest / "httpd.yaml").read_text(encoding="utf-8"))
    assert httpd == {"server_crt": "SERVER CERT", "server_key": "SERVER KEY"}
    ssh = yaml.safe_load((dest / "ssh.yaml").read_text(encoding="utf-8"))
    assert ssh == {
        "server_ssh_push_pub": "push pub",
        "server_ssh_push": "push key",
        "server_ssh_key_pub": "server key",
    }


def test_extract_config_without_optional_settings(fake_root, tmp_path):
    files = dict(REQUIRED_FILES)
    files["/etc/rhn/rhn.conf"] = "proxy.rhn_parent = server.example.com\n"
    _write_files(fake_root, files)
    dest = tmp_path / "out"
    dest.mkdir()

    with patch.dict(proxy.__grains__, {"fqdn": "proxy.example.com"}), patch.object(
        proxy.subprocess, "getoutput", MagicMock(side_effect=_apache_output)
    ):
        assert proxy._extract_config(str(dest)) == ""

    config = yaml.safe_load((dest / "config.yaml").read_text(encoding="utf-8"))
    assert config["email"] == ""
    assert "log_level" not in config


def test_extract_config_without_squid_cache_dir(fake_root, tmp_path):
    files = dict(REQUIRED_FILES)
    files["/etc/squid/squid.conf"] = "http_port 8080\n"
    _write_files(fake_root, files)
    dest = tmp_path / "out"
    dest.mkdir()

    error = proxy._extract_config(str(dest))

    assert "cache_dir" in error
    assert not os.listdir(str(dest))


def test_backup_reports_missing_files():
    with patch.object(proxy.os.path, "isfile", MagicMock(return_value=False)):
        with pytest.raises(proxy.CommandExecutionError) as err:
            proxy.backup()

    for path in ("/etc/rhn/rhn.conf", "/etc/squid/squid.conf"):
        assert path in str(err.value)


def _fake_extract_config(dest):
    for name in ("config.yaml", "httpd.yaml", "ssh.yaml"):
        with open(os.path.join(dest, name), "w", encoding="utf-8") as fd:
            fd.write("{}")
    return ""


def test_backup(tmp_path):
    work_dir = tmp_path / "backup"
    work_dir.mkdir()
    salt_mock = {"cp.push_dir": MagicMock(), "event.send": MagicMock()}

    with patch.object(proxy.os.path, "isfile", MagicMock(return_value=True)), patch(
        "tempfile.mkdtemp", MagicMock(return_value=str(work_dir))
    ), patch.object(
        proxy, "_get_available_files", MagicMock(return_value=[])
    ), patch.object(
        proxy, "_extract_config", _fake_extract_config
    ), patch.dict(
        proxy.__salt__, salt_mock
    ):
        files = proxy.backup()

    assert sorted(files) == [
        os.path.join("proxy_config", "config.yaml"),
        os.path.join("proxy_config", "httpd.yaml"),
        os.path.join("proxy_config", "ssh.yaml"),
    ]
    salt_mock["cp.push_dir"].assert_called_once_with(str(work_dir), upload_path="/")
    salt_mock["event.send"].assert_called_once_with(
        "suse/proxy/backup_finished", {"files": files}
    )
    assert not work_dir.exists()


def test_backup_includes_pxe_entries(tmp_path):
    work_dir = tmp_path / "backup"
    work_dir.mkdir()
    entry = _write_pxe_entry(tmp_path, "aa-bb-cc-dd-ee-ff")
    salt_mock = {
        "cp.push_dir": MagicMock(),
        "event.send": MagicMock(),
        "grains.get": MagicMock(return_value=7),
    }

    with patch.object(proxy.os.path, "isfile", MagicMock(return_value=True)), patch(
        "tempfile.mkdtemp", MagicMock(return_value=str(work_dir))
    ), patch.object(
        proxy, "_get_available_files", MagicMock(return_value=[entry])
    ), patch.object(
        proxy, "_extract_config", _fake_extract_config
    ), patch.dict(
        proxy.__salt__, salt_mock
    ):
        files = proxy.backup()

    assert os.path.join("proxy_config", "pxe_entries.yaml") in files


def test_backup_cleans_up_on_config_error(tmp_path):
    work_dir = tmp_path / "backup"
    work_dir.mkdir()
    salt_mock = {"cp.push_dir": MagicMock(), "event.send": MagicMock()}

    with patch.object(proxy.os.path, "isfile", MagicMock(return_value=True)), patch(
        "tempfile.mkdtemp", MagicMock(return_value=str(work_dir))
    ), patch.object(
        proxy, "_get_available_files", MagicMock(return_value=[])
    ), patch.object(
        proxy, "_extract_config", MagicMock(return_value="parse error")
    ), patch.dict(
        proxy.__salt__, salt_mock
    ):
        with pytest.raises(proxy.CommandExecutionError, match="parse error"):
            proxy.backup()

    salt_mock["cp.push_dir"].assert_not_called()
    salt_mock["event.send"].assert_not_called()
    assert not work_dir.exists()


@pytest.mark.parametrize(
    "status, files_present, expected",
    [
        (
            (0, "mgrpxy version 5.1.0"),
            True,
            {"mgrpxy_version": "mgrpxy version 5.1.0", "has_config": True},
        ),
        (
            (127, "mgrpxy: command not found"),
            False,
            {"mgrpxy_version": None, "has_config": False},
        ),
    ],
)
def test_info(status, files_present, expected):
    with patch.object(
        proxy.subprocess, "getstatusoutput", MagicMock(return_value=status)
    ), patch.object(proxy.os.path, "isfile", MagicMock(return_value=files_present)):
        assert proxy.info() == expected


def test_info_requires_all_config_files():
    def isfile(path):
        return not path.endswith("ssh.yaml")

    with patch.object(
        proxy.subprocess, "getstatusoutput", MagicMock(return_value=(0, "1.0"))
    ), patch.object(proxy.os.path, "isfile", isfile):
        assert proxy.info()["has_config"] is False
