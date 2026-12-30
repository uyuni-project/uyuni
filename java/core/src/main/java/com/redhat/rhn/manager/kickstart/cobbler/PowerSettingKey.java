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

package com.redhat.rhn.manager.kickstart.cobbler;

/**
 * Power management settings keys, used as UI form fields and API map keys.
 */
public enum PowerSettingKey {
    TYPE("powerType"),
    ADDRESS("powerAddress"),
    USERNAME("powerUsername"),
    PASSWORD("powerPassword"),
    ID("powerId");

    private final String key;

    PowerSettingKey(String keyIn) {
        key = keyIn;
    }

    /**
     * @return the key used in the UI form and in the API map
     */
    public String getKey() {
        return key;
    }
}
