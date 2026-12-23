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
package org.uyuni.search.index;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

class IndexDefinitionsTest {

    /** The object types of the old server in rhnIndexerWork. */
    private static final Set<String> OLD_SERVER = Set.of("package", "errata", "server", "hwdevice", "snapshot_tag",
            "server_custom_info", "xccdf_ident");

    @Test
    void theCheckpointsHaveTheirOwnNamesSoThatBothServersCanRunOnOneDatabase() {
        List<IndexDefinition> definitions = IndexDefinitions.all();
        Set<String> seen = new HashSet<>();
        for (IndexDefinition definition : definitions) {
            assertTrue(definition.objectType().startsWith("uyuni-search/"), definition.objectType());
            assertTrue(!OLD_SERVER.contains(definition.objectType()), definition.objectType());
            // the column is VARCHAR(40)
            assertTrue(definition.objectType().length() <= 40, definition.objectType());
            assertTrue(seen.add(definition.objectType()), "duplicate " + definition.objectType());
        }
        assertEquals(7, seen.size());
    }
}
