/*
 * Copyright (c) 2026 SUSE LLC
 *
 * This software is licensed to you under the GNU General Public License,
 * version 2 (GPLv2). There is NO WARRANTY for this software, express or
 * implied, including the implied warranties of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. You should have received a copy of GPLv2
 * along with this software; if not, see
 * http://www.gnu.org/licenses/old-licenses/gpl-2.0.txt.
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */

package com.redhat.rhn.domain.rhnpackage;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

public class PackageSearchTypeTest {

    @Test
    public void testFromValueMatchesFormValues() {
        assertEquals(PackageSearchType.RELEVANT, PackageSearchType.fromValue("relevant"));
        assertEquals(PackageSearchType.CHANNEL, PackageSearchType.fromValue("channel"));
        assertEquals(PackageSearchType.ARCHITECTURE, PackageSearchType.fromValue("architecture"));
        assertEquals(PackageSearchType.ALL, PackageSearchType.fromValue("all"));
    }

    @Test
    public void testFromValueFallsBackToAll() {
        assertEquals(PackageSearchType.ALL, PackageSearchType.fromValue("unknown"));
        assertEquals(PackageSearchType.ALL, PackageSearchType.fromValue(null));
    }
}
