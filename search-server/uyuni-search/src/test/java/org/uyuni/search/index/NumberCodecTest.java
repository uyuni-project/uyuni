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

class NumberCodecTest {

    @Test
    void matchesTheLucene2Encoding() {
        assertEquals("00000000000000", NumberCodec.encode(0));
        assertEquals("01y2p0ij32e8e7", NumberCodec.encode(Long.MAX_VALUE));
        assertEquals("-0000000000000", NumberCodec.encode(Long.MIN_VALUE));
    }

    @Test
    void stringOrderIsNumericOrder() {
        long[] numbers = {Long.MIN_VALUE, -1000, -1, 0, 4, 10, 4096, 2_000_000, Long.MAX_VALUE};
        for (int i = 1; i < numbers.length; i++) {
            assertTrue(NumberCodec.encode(numbers[i - 1]).compareTo(NumberCodec.encode(numbers[i])) < 0,
                    numbers[i - 1] + " < " + numbers[i]);
        }
    }

    @Test
    void decodeReversesEncode() {
        for (long number : new long[] {Long.MIN_VALUE, -123456789, -1, 0, 7, 36, 987654321012L, Long.MAX_VALUE}) {
            assertEquals(number, NumberCodec.decode(NumberCodec.encode(number)));
        }
    }
}
