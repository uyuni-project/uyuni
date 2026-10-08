/*
 * Copyright (c) 2026 SUSE LLC
 *
 * This software is licensed to you under the GNU General Public License,
 * version 2 (GPLv2). There is NO WARRANTY for this software, express or
 * implied, including the implied warranties of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE.
 */
package com.suse.vex;

/** Status values persisted from the supported CSAF VEX mappings. */
public enum VEXStatus {
    NOT_AFFECTED,
    AFFECTED,
    PATCHED,
    UNDER_INVESTIGATION,
    UNKNOWN;

    public static VEXStatus fromDatabase(Object value) {
        if (value == null) {
            return UNKNOWN;
        }
        try {
            return valueOf(value.toString().toUpperCase());
        }
        catch (IllegalArgumentException e) {
            return UNKNOWN;
        }
    }
}
