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
package com.suse.manager.webui.controllers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.google.gson.JsonParser;

import org.junit.jupiter.api.Test;

/**
 * Tests the input accepted by the Btrfs snapshot actions.
 */
public class SnapshotsControllerTest {

    @Test
    public void testCreateAcceptsAnOptionalDescription() {
        assertEquals("", SnapshotsController.parseDescription(JsonParser.parseString("{}")));
        assertEquals("Before maintenance", SnapshotsController.parseDescription(
                JsonParser.parseString("{\"description\":\" Before maintenance \"}")));
    }

    @Test
    public void testCreateRejectsTheWrongDescriptionTypeAndLength() {
        assertThrows(IllegalArgumentException.class,
                () -> SnapshotsController.parseDescription(JsonParser.parseString("{\"description\":123}")));
        assertThrows(IllegalArgumentException.class, () -> SnapshotsController.parseDescription(
                JsonParser.parseString("{\"description\":\"" + "x".repeat(256) + "\"}")));
    }

    @Test
    public void testDeleteOnlyAcceptsPositiveSnapshotNumbers() {
        assertEquals(12, SnapshotsController.parseNumber(JsonParser.parseString("{\"number\":12}")));
        assertEquals(4294967295L, SnapshotsController.parseNumber(JsonParser.parseString("{\"number\":4294967295}")));
        for (String body : new String[]{"{}", "{\"number\":0}", "{\"number\":-1}", "{\"number\":\"12\"}"}) {
            assertThrows(IllegalArgumentException.class,
                    () -> SnapshotsController.parseNumber(JsonParser.parseString(body)));
        }
        assertThrows(ArithmeticException.class,
                () -> SnapshotsController.parseNumber(JsonParser.parseString("{\"number\":12.5}")));
    }
}
