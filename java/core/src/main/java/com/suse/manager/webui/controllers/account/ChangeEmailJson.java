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

import com.redhat.rhn.domain.user.User;

/**
 * The data shown on the change email pages
 */
public class ChangeEmailJson {

    private final Long uid;
    private final String email;
    private final int maxEmailLength;

    /**
     * Constructor
     * @param user the user whose email is changed
     * @param maxEmailLengthIn the maximum length of an email address
     */
    public ChangeEmailJson(User user, int maxEmailLengthIn) {
        uid = user.getId();
        email = user.getEmail() == null ? "" : user.getEmail();
        maxEmailLength = maxEmailLengthIn;
    }

    /**
     * @return the id of the user
     */
    public Long getUid() {
        return uid;
    }

    /**
     * @return the current email address
     */
    public String getEmail() {
        return email;
    }

    /**
     * @return the maximum length of an email address
     */
    public int getMaxEmailLength() {
        return maxEmailLength;
    }
}
