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

package com.suse.manager.webui.controllers.account;

/**
 * The new email address submitted from the change email pages
 */
public class ChangeEmailRequest {

    private Long uid;
    private String email;

    /**
     * @return the id of the user to update, only used by the user administration page
     */
    public Long getUid() {
        return uid;
    }

    /**
     * @param uidIn the id of the user to update
     */
    public void setUid(Long uidIn) {
        uid = uidIn;
    }

    /**
     * @return the new email address
     */
    public String getEmail() {
        return email;
    }

    /**
     * @param emailIn the new email address
     */
    public void setEmail(String emailIn) {
        email = emailIn;
    }
}
