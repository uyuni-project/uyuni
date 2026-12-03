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

import com.redhat.rhn.common.conf.UserDefaults;
import com.redhat.rhn.common.localization.LocalizationService;
import com.redhat.rhn.domain.user.User;
import com.redhat.rhn.frontend.struts.Scrubber;
import com.redhat.rhn.manager.user.UserManager;

import org.apache.commons.lang3.StringUtils;

import java.util.List;

import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;

/**
 * Reads and updates the email of a user, like the former Struts ChangeEmailSetupAction and ChangeEmailAction
 */
public class ChangeEmailService {

    /**
     * Get the data to show for a user
     * @param user the user whose email is changed
     * @return the data to show
     */
    public ChangeEmailJson getDetails(User user) {
        return new ChangeEmailJson(user, UserDefaults.get().getMaxEmailLength());
    }

    /**
     * Validate the new email and store it if it is valid
     * @param user the user to update
     * @param newEmail the new email
     * @return the localized error messages, empty if the email was updated
     */
    public List<String> update(User user, String newEmail) {
        LocalizationService ls = LocalizationService.getInstance();
        // Same input cleaning the Struts form applied
        String email = StringUtils.defaultString((String) Scrubber.scrub(newEmail));

        if (email.equals(user.getEmail())) {
            return List.of(ls.getMessage("error.same_email"));
        }
        try {
            new InternetAddress(email).validate();
        }
        catch (AddressException e) {
            return List.of(ls.getMessage("error.addr_invalid", email));
        }

        user.setEmail(email);
        UserManager.storeUser(user);
        return List.of();
    }
}
