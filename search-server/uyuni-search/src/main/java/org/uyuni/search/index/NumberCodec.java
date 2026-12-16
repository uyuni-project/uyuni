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

/**
 * Fixed width base-36 encoding of longs, compatible with the {@code NumberTools} of Lucene 2.x, so that the
 * string order of the encoded values is the numeric order. This is what lets range queries on keyword fields
 * work, e.g. {@code ram:{0 TO 4096}}.
 */
public final class NumberCodec {

    private static final int RADIX = 36;
    private static final int DIGITS = 13;
    private static final String MIN_STRING_VALUE = "-0000000000000";

    private NumberCodec() {
    }

    /**
     * @param value a number
     * @return the encoded 14 character string
     */
    public static String encode(long value) {
        if (value == Long.MIN_VALUE) {
            return MIN_STRING_VALUE;
        }
        StringBuilder out = new StringBuilder(DIGITS + 1);
        long magnitude = value;
        if (value < 0) {
            out.append('-');
            magnitude = Long.MAX_VALUE + value + 1;
        }
        else {
            out.append('0');
        }
        String digits = Long.toString(magnitude, RADIX);
        out.append("0".repeat(DIGITS - digits.length())).append(digits);
        return out.toString();
    }

    /**
     * @param encoded a string made by {@link #encode(long)}
     * @return the number
     */
    public static long decode(String encoded) {
        if (MIN_STRING_VALUE.equals(encoded)) {
            return Long.MIN_VALUE;
        }
        long magnitude = Long.parseLong(encoded.substring(1), RADIX);
        return encoded.charAt(0) == '-' ? magnitude - Long.MAX_VALUE - 1 : magnitude;
    }
}
