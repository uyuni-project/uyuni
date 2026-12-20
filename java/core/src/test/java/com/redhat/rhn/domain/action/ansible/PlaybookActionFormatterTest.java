/*
 * Copyright (c) 2026 Neev Rambhia <neev.rambhia20may2008@gmail.com>
 *
 * This software is licensed to you under the GNU General Public License,
 * version 2 (GPLv2). There is NO WARRANTY for this software, express or
 * implied, including the implied warranties of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. You should have received a copy of GPLv2
 * along with this software; if not, see
 * http://www.gnu.org/licenses/old-licenses/gpl-2.0.txt.
 *
 * SPDX-License-Identifier: GPL-2.0-only
 *
 * Red Hat trademarks are not licensed under GPLv2. No permission is
 * granted to use or replicate Red Hat trademarks that are incorporated
 * in this software or its documentation.
 */
package com.redhat.rhn.domain.action.ansible;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/**
 * Tests for {@link PlaybookActionFormatter}.
 */
public class PlaybookActionFormatterTest {

    /**
     * Tests {@link PlaybookActionFormatter#getRelatedObjectDescription()}.
     */
    @Test
    public void testGetRelatedObjectDescription() {
        PlaybookAction action = new PlaybookAction();
        PlaybookActionFormatter formatter = new PlaybookActionFormatter(action);

        assertEquals("", formatter.getRelatedObjectDescription());

        PlaybookActionDetails details = new PlaybookActionDetails();
        details.setPlaybookPath("/srv/ansible/playbooks/site.yml");
        action.setDetails(details);

        assertEquals("site.yml", formatter.getRelatedObjectDescription());

        details.setPlaybookPath("/srv/ansible/playbooks/<test>.yml");
        assertEquals("&lt;test&gt;.yml", formatter.getRelatedObjectDescription());
    }
}
