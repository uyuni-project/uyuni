# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: GPL-2.0-only

"""Unit tests for uyuni.common.rhn_rpm"""

from unittest.mock import patch

import pytest
import rpm

from uyuni.common.rhn_rpm import RPM_Header

MODULE = "perl:5.26:8000020190628143813:9fe1d287:x86_64"


@pytest.mark.parametrize(
    "disttag, expected",
    [
        # newer rpm bindings return str, older ones bytes
        (f"module({MODULE})", MODULE),
        (f"module({MODULE})".encode(), MODULE),
        ("el8", None),
    ],
)
def test_modularity_label_from_disttag(disttag, expected):
    with patch.object(RPM_Header, "_extract_signatures"):
        header = RPM_Header({rpm.RPMTAG_DISTTAG: disttag})
    assert header.modularity_label() == expected
