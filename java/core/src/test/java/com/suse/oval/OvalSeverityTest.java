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

package com.suse.oval;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullSource;

import java.util.stream.Stream;

public class OvalSeverityTest {

    static Stream<Arguments> ovalValues() {
        return Stream.of(
                Arguments.of("Critical", OvalSeverity.CRITICAL),
                Arguments.of("Important", OvalSeverity.IMPORTANT),
                Arguments.of("Moderate", OvalSeverity.MODERATE),
                Arguments.of("Low", OvalSeverity.LOW),
                Arguments.of("High", OvalSeverity.IMPORTANT),
                Arguments.of("Medium", OvalSeverity.MODERATE),
                Arguments.of("Negligible", OvalSeverity.LOW),
                Arguments.of("  important ", OvalSeverity.IMPORTANT),
                Arguments.of("LOW", OvalSeverity.LOW),
                Arguments.of("Not set", OvalSeverity.UNKNOWN),
                Arguments.of("Untriaged", OvalSeverity.UNKNOWN),
                Arguments.of("", OvalSeverity.UNKNOWN)
        );
    }

    @ParameterizedTest
    @MethodSource("ovalValues")
    public void testFromOval(String ovalValue, OvalSeverity expected) {
        assertEquals(expected, OvalSeverity.fromOval(ovalValue));
    }

    @ParameterizedTest
    @NullSource
    public void testFromOvalNull(String ovalValue) {
        assertEquals(OvalSeverity.UNKNOWN, OvalSeverity.fromOval(ovalValue));
    }

    @ParameterizedTest
    @EnumSource(value = OvalSeverity.class, names = {"CRITICAL", "LOW"})
    public void testToDbValue(OvalSeverity severity) {
        assertEquals(severity.name(), severity.toDbValue());
    }

    @Test
    public void testUnknownIsStoredAsNull() {
        assertNull(OvalSeverity.UNKNOWN.toDbValue());
    }
}
