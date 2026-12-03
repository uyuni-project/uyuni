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
package com.redhat.rhn.domain.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class MinionSummaryTest {

    /**
     * Action chains look up the Salt calls built for the copy with the original summary, so both must be equal.
     */
    @Test
    void testWithoutTransactionalUpdateEqualsOriginal() {
        MinionSummary original = new MinionSummary(1000010001L, "minion.example.com", "ID-1000010001",
                "machine-id", "default", "SL-Micro", true);

        MinionSummary copy = original.withoutTransactionalUpdate();

        assertTrue(original.isTransactionalUpdate());
        assertFalse(copy.isTransactionalUpdate());
        assertEquals(original, copy);
        assertEquals(original.hashCode(), copy.hashCode());
        assertEquals(original.getServerId(), copy.getServerId());
        assertEquals(original.getMinionId(), copy.getMinionId());
        assertEquals(original.getMachineId(), copy.getMachineId());
        assertEquals(original.getOs(), copy.getOs());
        assertEquals(original.isSshPush(), copy.isSshPush());
    }
}
