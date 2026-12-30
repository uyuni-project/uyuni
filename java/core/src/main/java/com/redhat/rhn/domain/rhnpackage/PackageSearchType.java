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

package com.redhat.rhn.domain.rhnpackage;

import java.util.Arrays;

/**
 * Where to look for packages in a package search.
 */
public enum PackageSearchType {
    RELEVANT("relevant"),
    CHANNEL("channel"),
    ARCHITECTURE("architecture"),
    ALL("all");

    private final String value;

    PackageSearchType(String valueIn) {
        value = valueIn;
    }

    /**
     * @return the value used in the package search form
     */
    public String getValue() {
        return value;
    }

    /**
     * Get the search type for a package search form value.
     * @param valueIn the form value
     * @return the matching search type, {@link #ALL} if no type matches
     */
    public static PackageSearchType fromValue(String valueIn) {
        return Arrays.stream(values())
                .filter(type -> type.value.equals(valueIn))
                .findFirst()
                .orElse(ALL);
    }
}
