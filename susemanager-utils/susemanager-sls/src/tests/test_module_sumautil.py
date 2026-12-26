# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: Apache-2.0

"""
Author: mc@suse.com
"""

# pylint: disable-next=unused-import
import sys
import os
import socket

from unittest.mock import MagicMock, patch

import pytest

from . import mockery

mockery.setup_environment()

# pylint: disable-next=wrong-import-position
from ..modules import sumautil


def test_livepatching_kernelliveversion():
    """
    Test kernel_live_version.

    :return:
    """

    sumautil.log = MagicMock()
    with patch.object(sumautil, "_which_bin", return_value="/bogus/path"):
        mock = MagicMock(
            side_effect=[
                {"retcode": 0, "stdout": "ready"},
                {
                    "retcode": 0,
                    "stdout": mockery.get_test_data("livepatching-1.sample"),
                },
            ]
        )
        with patch.dict(sumautil.__salt__, {"cmd.run_all": mock}):
            out = sumautil.get_kernel_live_version()
            # pylint: disable-next=unidiomatic-typecheck
            assert type(out) == dict
            assert "mgr_kernel_live_version" in out
            assert out["mgr_kernel_live_version"] == "kgraft_patch_1_2_2"

        mock = MagicMock(
            side_effect=[
                {"retcode": 0, "stdout": "ready"},
                {
                    "retcode": 0,
                    "stdout": mockery.get_test_data("livepatching-2.sample"),
                },
            ]
        )
        with patch.dict(sumautil.__salt__, {"cmd.run_all": mock}):
            out = sumautil.get_kernel_live_version()
            # pylint: disable-next=unidiomatic-typecheck
            assert type(out) == dict
            assert "mgr_kernel_live_version" in out
            assert out["mgr_kernel_live_version"] == "kgraft_patch_2_2_1"

    with patch.object(sumautil, "_which_bin", return_value=None):
        out = sumautil.get_kernel_live_version()
        assert out is None


KLP_PATCHES = """livepatch_6_4_0-150600_23_25-default
    active: 0
livepatch_6_4_0-150600_23_30-default
    active: 1
"""


def _klp_mock(*results):
    return MagicMock(side_effect=[dict(r) for r in results])


def test_livepatching_waits_until_ready():
    run_all = _klp_mock(
        {"retcode": 0, "stdout": "in_progress"},
        {"retcode": 0, "stdout": "in_progress"},
        {"retcode": 0, "stdout": "ready\n"},
        {"retcode": 0, "stdout": KLP_PATCHES},
    )
    sleep = MagicMock()
    with patch.object(sumautil, "_which_bin", return_value="/usr/bin/klp"), patch.dict(
        sumautil.__salt__, {"cmd.run_all": run_all}
    ), patch.object(sumautil.time, "sleep", sleep):
        out = sumautil.get_kernel_live_version()

    assert out == {"mgr_kernel_live_version": "livepatch_6_4_0-150600_23_30-default"}
    assert sleep.call_count == 2
    assert run_all.call_args_list[0][0][0] == "/usr/bin/klp status"
    assert run_all.call_args_list[-1][0][0] == "/usr/bin/klp -v patches"


@pytest.mark.parametrize(
    "patches",
    [
        {"retcode": 1, "stdout": KLP_PATCHES},
        {"retcode": 0, "stdout": "livepatch_6_4_0-150600_23_25-default\n    active: 0"},
        {"retcode": 0, "stdout": "# no patches loaded\n"},
    ],
)
def test_livepatching_without_active_patch(patches):
    run_all = _klp_mock({"retcode": 0, "stdout": "ready"}, patches)
    with patch.object(sumautil, "_which_bin", return_value="/usr/bin/klp"), patch.dict(
        sumautil.__salt__, {"cmd.run_all": run_all}
    ):
        assert sumautil.get_kernel_live_version() is None


def test_livepatching_command_failure():
    run_all = MagicMock(side_effect=RuntimeError("klp crashed"))
    with patch.object(sumautil, "_which_bin", return_value="/usr/bin/klp"), patch.dict(
        sumautil.__salt__, {"cmd.run_all": run_all}
    ):
        assert sumautil.get_kernel_live_version() is None


@pytest.mark.parametrize("kernel, expected", [("Linux", "sumautil"), ("AIX", False)])
def test_virtual(kernel, expected):
    with patch.object(sumautil, "__grains__", {"kernel": kernel}, create=True):
        assert sumautil.__virtual__() == expected


def test_cat():
    run_all = MagicMock(return_value={"retcode": 0, "stdout": "content", "stderr": ""})
    with patch.dict(sumautil.__salt__, {"cmd.run_all": run_all}):
        assert sumautil.cat("/etc/machine-id") == {"retcode": 0, "stdout": "content"}

    run_all.assert_called_once_with("cat /etc/machine-id", output_loglevel="quiet")


def test_cat_missing_file():
    run_all = MagicMock(
        return_value={"retcode": 1, "stdout": "", "stderr": "No such file"}
    )
    with patch.dict(sumautil.__salt__, {"cmd.run_all": run_all}):
        assert sumautil.cat("/missing") == {"retcode": 1, "stderr": "No such file"}


def _getaddrinfo(addresses):
    def getaddrinfo(host, port, family):
        if host != "uyuni.example.com" or family not in addresses:
            raise socket.gaierror("Name or service not known")
        return [(family, None, None, "", (addresses[family], port))]

    return getaddrinfo


def test_primary_ips():
    addresses = {socket.AF_INET: "192.168.1.10", socket.AF_INET6: "fd00::10"}
    get_route = MagicMock(side_effect=lambda ip: {"source": "local-" + ip})

    with patch.object(
        sumautil, "__opts__", {"master": "uyuni.example.com"}, create=True
    ), patch.dict(sumautil.__salt__, {"network.get_route": get_route}), patch.object(
        sumautil.socket, "getaddrinfo", _getaddrinfo(addresses)
    ):
        assert sumautil.primary_ips() == {
            "IPv4": {"source": "local-192.168.1.10"},
            "IPv6": {"source": "local-fd00::10"},
        }


def test_primary_ips_ipv4_only():
    addresses = {socket.AF_INET: "192.168.1.10"}
    get_route = MagicMock(return_value={"source": "192.168.1.2"})

    with patch.object(
        sumautil, "__opts__", {"master": "uyuni.example.com"}, create=True
    ), patch.dict(sumautil.__salt__, {"network.get_route": get_route}), patch.object(
        sumautil.socket, "getaddrinfo", _getaddrinfo(addresses)
    ):
        assert sumautil.primary_ips() == {"IPv4": {"source": "192.168.1.2"}}

    get_route.assert_called_once_with("192.168.1.10")


@pytest.fixture(name="sysfs_net")
def fixture_sysfs_net(tmp_path):
    """
    Fake /sys/class/net with a physical interface, a bridge and a virtual device.
    """
    driver = tmp_path / "drivers" / "e1000e"
    driver.mkdir(parents=True)
    (tmp_path / "net" / "eth0" / "device").mkdir(parents=True)
    os.symlink(str(driver), str(tmp_path / "net" / "eth0" / "device" / "driver"))
    (tmp_path / "net" / "br0" / "bridge").mkdir(parents=True)
    (tmp_path / "net" / "lo").mkdir(parents=True)

    with patch.object(sumautil, "SYSFS_NET_PATH", str(tmp_path / "net")):
        yield tmp_path / "net"


@pytest.mark.parametrize(
    "iface, expected",
    [("eth0", "e1000e"), ("br0", "bridge"), ("lo", None), ("missing", None)],
)
def test_get_net_module(sysfs_net, iface, expected):
    assert sysfs_net.is_dir()
    assert sumautil.get_net_module(iface) == expected


def test_get_net_modules(sysfs_net):
    assert sysfs_net.is_dir()
    assert sumautil.get_net_modules() == {"eth0": "e1000e", "br0": "bridge", "lo": None}


def test_get_net_modules_without_interfaces(tmp_path):
    with patch.object(sumautil, "SYSFS_NET_PATH", str(tmp_path)):
        assert sumautil.get_net_modules() is None


def test_instance_flavor_outside_public_cloud():
    run_stdout = MagicMock()
    with patch.object(sumautil, "__grains__", {}, create=True), patch.dict(
        sumautil.__salt__, {"cmd.run_stdout": run_stdout}
    ):
        assert (
            sumautil.instance_flavor() == "This minion does not run in a public cloud."
        )

    run_stdout.assert_not_called()


@pytest.mark.parametrize("flavor", ["PAYG", "BYOS"])
def test_instance_flavor(flavor):
    run_stdout = MagicMock(return_value=flavor)
    with patch.object(
        sumautil, "__grains__", {"instance_id": "i-0123"}, create=True
    ), patch.dict(sumautil.__salt__, {"cmd.run_stdout": run_stdout}):
        assert sumautil.instance_flavor() == flavor

    run_stdout.assert_called_once_with(
        "instance-flavor-check", success_retcodes=[10, 11]
    )


def test_instance_flavor_command_failure():
    run_stdout = MagicMock(side_effect=sumautil.CommandExecutionError("failed"))
    with patch.object(
        sumautil, "__grains__", {"instance_id": "i-0123"}, create=True
    ), patch.dict(sumautil.__salt__, {"cmd.run_stdout": run_stdout}):
        assert sumautil.instance_flavor() == "unknown"
