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
package com.suse.manager.webui.controllers.channels;

/**
 * The per-user subscription and GPG check settings submitted from the channel details page
 */
public class ChannelDetailsRequest {

    /** Every user of the organization may subscribe to the channel */
    public static final String GLOBAL_ALL = "all";
    /** Only selected users of the organization may subscribe to the channel */
    public static final String GLOBAL_SELECTED = "selected";

    private Long cid;
    private String global;
    private boolean gpgCheck;

    /**
     * @return the id of the channel to update
     */
    public Long getCid() {
        return cid;
    }

    /**
     * @param cidIn the id of the channel to update
     */
    public void setCid(Long cidIn) {
        cid = cidIn;
    }

    /**
     * @return "all" if every user of the organization may subscribe, "selected" otherwise
     */
    public String getGlobal() {
        return global;
    }

    /**
     * @param globalIn "all" if every user of the organization may subscribe, "selected" otherwise
     */
    public void setGlobal(String globalIn) {
        global = globalIn;
    }

    /**
     * @return whether the GPG check is enabled
     */
    public boolean isGpgCheck() {
        return gpgCheck;
    }

    /**
     * @param gpgCheckIn whether the GPG check is enabled
     */
    public void setGpgCheck(boolean gpgCheckIn) {
        gpgCheck = gpgCheckIn;
    }

    /**
     * @return true if the request has a channel id and a known subscription mode
     */
    public boolean isValid() {
        return cid != null && (GLOBAL_ALL.equals(global) || GLOBAL_SELECTED.equals(global));
    }
}
