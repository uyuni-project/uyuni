# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: Apache-2.0

"""Tests for the package states, rendered with salt-call."""

import json
import subprocess
import sys
from pathlib import Path

import pytest

PACKAGES_DIR = Path(__file__).resolve().parents[2] / "salt" / "packages"

# YAML reads these versions as numbers if they are not quoted
VERSIONS = ["2.680", "0.10", "1:2.0", "1.2-3"]


def render_sls(sls, tmp_path, grains, pillar):
    """
    Render the state file with "salt-call --local slsutil.renderer".

    It runs in its own process, because other tests replace the salt modules
    with mocks.
    """
    pillar_dir = tmp_path / "pillar"
    pillar_dir.mkdir()
    (pillar_dir / "top.sls").write_text(json.dumps({"base": {"*": ["test"]}}))
    (pillar_dir / "test.sls").write_text(json.dumps(pillar))
    (tmp_path / "minion").write_text(
        json.dumps(
            {
                "id": "test",
                "root_dir": str(tmp_path),
                "pillar_roots": {"base": [str(pillar_dir)]},
                "grains": grains,
            }
        )
    )
    output = subprocess.check_output(
        [
            sys.executable,
            "-c",
            "from salt.scripts import salt_call; salt_call()",
            "--local",
            "--config-dir",
            str(tmp_path),
            "--out",
            "json",
            "slsutil.renderer",
            str(PACKAGES_DIR / sls),
        ]
    )
    return json.loads(output.decode())["local"]


@pytest.mark.parametrize(
    "grains, name",
    [
        ({"os_family": "Debian"}, "pkg{}:amd64"),
        (
            {"os_family": "Suse", "__suse_reserved_pkg_all_versions_support": True},
            "pkg{}.amd64",
        ),
        (
            {"os_family": "RedHat", "__suse_reserved_pkg_all_versions_support": False},
            "pkg{}",
        ),
    ],
)
@pytest.mark.parametrize("sls", ["pkginstall.sls", "pkgdownload.sls", "pkgremove.sls"])
def test_package_versions_stay_strings(sls, grains, name, tmp_path):
    pkgs = [[f"pkg{i}", "amd64", version] for i, version in enumerate(VERSIONS)]
    pillar = {"param_pkgs": pkgs, "param_pkgs_duplicates": pkgs}

    rendered = render_sls(sls, tmp_path, grains, pillar)

    rendered_pkgs = [
        pkg
        for state in rendered.values()
        if isinstance(state, dict)
        for args in state.values()
        for arg in args
        for pkg in arg.get("pkgs", [])
    ]
    expected = [{name.format(i): version} for i, version in enumerate(VERSIONS)]
    # pkgremove.sls has an additional state for each duplicate package
    if sls == "pkgremove.sls":
        expected *= 2
    assert rendered_pkgs == expected
