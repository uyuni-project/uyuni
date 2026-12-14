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
package com.redhat.rhn.domain.action.salt;

import static org.junit.jupiter.api.Assertions.assertFalse;

import org.junit.jupiter.api.Test;

import java.util.Map;

public class StateResultTest {

    @Test
    public void testChangesHaveNoLiteralNewlineEscape() {
        Map<String, Object> values = Map.of("changes", Map.of("diff", "line1 \nline2"));
        StateResult result = new StateResult(Map.entry("file_|-a_|-a_|-managed", values));
        assertFalse(result.getChanges().contains("\\n"));
    }
}
