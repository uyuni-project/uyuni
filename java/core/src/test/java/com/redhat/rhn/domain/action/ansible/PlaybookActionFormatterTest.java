/*
 * SPDX-FileCopyrightText: 2026 SUSE LLC
 *
 * SPDX-License-Identifier: GPL-2.0-only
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
