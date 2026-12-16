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
package com.redhat.rhn.frontend.xmlrpc.serializer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.redhat.rhn.frontend.dto.SystemOverview;

import com.suse.manager.api.SerializedApiResponse;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

/**
 * Tests for {@link SystemOverviewSerializer} and {@link SystemOverview#isKickstarting()}.
 */
public class SystemOverviewSerializerTest {

    @Test
    public void testSerializeWithUnsetKickstarting() {
        SystemOverview dto = new SystemOverview();
        dto.setId(1000010000L);
        dto.setName("proxy.example.com");

        assertFalse(dto.isKickstarting());

        SerializedApiResponse response = new SystemOverviewSerializer().serialize(dto);
        Map<String, Object> properties = new HashMap<>();
        response.forEach(properties::put);
        assertEquals(Boolean.FALSE, properties.get("kickstarting"));
    }
}
