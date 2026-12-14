#  pylint: disable=missing-module-docstring,invalid-name
#
# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: GPL-2.0-only

from unittest.mock import MagicMock

import pytest
from spacewalk.server.importlib.importLib import SourcePackage
from spacewalk.server.importlib.packageImport import (
    SourcePackageImport,
    package_group_name,
)


@pytest.mark.parametrize(
    "group,expected",
    [
        ("System/Libraries", "System/Libraries"),
        (" System/Libraries\n", "System/Libraries"),
        ("a" * 150, "a" * 100),
        ("a" * 99 + " b", "a" * 99),
        ("®" * 150, "®" * 100),
    ],
)
def test_package_group_name(group, expected):
    assert package_group_name(group) == expected


def test_import_long_package_group():
    group = (
        "Intel® FPGA Add-on using Intel® Quartus® Prime Pro 19.2 software supporting "
        "the Intel® FPGA Programmable Acceleration Cards (PAC): Intel® PAC® with "
        "Intel® Arria® 10 GX FPGA, Intel® FPGA PAC® D5005"
    )
    package = SourcePackage()
    package.populate(
        {
            "name": "intel-fpga",
            "version": "19.2",
            "release": "1",
            "arch": "src",
            "org_id": 1,
            "package_group": group,
            "source_rpm": "intel-fpga-19.2-1.src.rpm",
            "checksum_type": "sha256",
            "checksum": "0123456789abcdef",
            "sigchecksum_type": "md5",
            "sigchecksum": "fedcba9876543210",
        }
    )

    backend = MagicMock()
    backend.lookupPackageGroups.side_effect = lambda groups: groups.update(
        dict.fromkeys(groups, 42)
    )
    importer = SourcePackageImport([package], backend)
    importer.preprocess()
    importer.fix()

    assert importer.groups == {
        "Intel® FPGA Add-on using Intel® Quartus® Prime Pro 19.2 software supporting "
        "the Intel® FPGA Programm": 42
    }
    assert package["package_group"] == 42
